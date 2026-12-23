package me.cortex.voxy.client.core.vk;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import me.cortex.voxy.client.core.gl.shader.ShaderType;
import me.cortex.voxy.common.Logger;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.*;
import org.lwjgl.vulkan.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL46C.*;
import static org.lwjgl.vulkan.KHRSynchronization2.*;
import static org.lwjgl.vulkan.VK12.*;

public final class VulkanGL {
    private static final class Handles<T> extends Int2ObjectOpenHashMap<T> {
        private int last;

        int add(T item) {
            this.put(++this.last, item);
            return this.last;
        }
    }

    private static final class BufferRange {
        private int id;
        private long offset;
        private long size;
    }

    private record ImageBinding(VulkanTexture texture, int level) {}

    private record Access(long handle, long x0, long x1, long y0, long y1, boolean write) {
        boolean conflicts(Access other) {
            return this.handle == other.handle && (this.write || other.write)
                    && this.x0 < other.x1 && other.x0 < this.x1 && this.y0 < other.y1 && other.y0 < this.y1;
        }
    }

    private static final int MAX_BINDINGS = 128;
    private static final int QUERY_COUNT = 4096;
    private static final long WHOLE_ACCESS = VK_ACCESS_2_MEMORY_READ_BIT_KHR | VK_ACCESS_2_MEMORY_WRITE_BIT_KHR;

    private static final VulkanDevice DEVICE = (VulkanDevice) ((FrontendGpuDevice) RenderSystem.getDevice()).backend;
    static final VkDevice VK = DEVICE.vkDevice();
    static final VulkanCommandEncoder ENCODER = DEVICE.createCommandEncoder();

    public static final int VENDOR;
    public static final boolean SUPPORTED;
    public static final long MAX_STORAGE_RANGE;
    public static final int STORAGE_ALIGNMENT;
    public static final long DEDICATED_MEMORY;
    private static final long MAX_UNIFORM_RANGE;
    private static final float TIMESTAMP_PERIOD;
    private static final int HEAP;
    private static final long QUERIES;

    private static final Handles<VulkanBuffer> BUFFERS = new Handles<>();
    private static final Handles<VulkanTexture> TEXTURES = new Handles<>();
    private static final Handles<VulkanSampler> SAMPLERS = new Handles<>();
    private static final Handles<VulkanFramebuffer> FRAMEBUFFERS = new Handles<>();
    private static final Handles<VulkanProgram> PROGRAMS = new Handles<>();
    private static final Handles<GpuFence> FENCES = new Handles<>();
    private static final IntArrayList FREE_QUERIES = new IntArrayList();
    private static final Reference2IntOpenHashMap<GpuTextureView> EXTERNAL_TEXTURES = new Reference2IntOpenHashMap<>();
    private static final Reference2IntOpenHashMap<GpuBuffer> EXTERNAL_BUFFERS = new Reference2IntOpenHashMap<>();
    private static final Reference2IntOpenHashMap<GpuSampler> EXTERNAL_SAMPLERS = new Reference2IntOpenHashMap<>();
    private static final Long2IntOpenHashMap EXTERNAL_VIEWS = new Long2IntOpenHashMap();

    private static final BufferRange[] UNIFORM_BUFFERS = new BufferRange[MAX_BINDINGS];
    private static final BufferRange[] STORAGE_BUFFERS = new BufferRange[MAX_BINDINGS];
    private static final int[] TEXTURE_UNITS = new int[MAX_BINDINGS];
    private static final int[] SAMPLER_UNITS = new int[MAX_BINDINGS];
    private static final ImageBinding[] IMAGE_UNITS = new ImageBinding[MAX_BINDINGS];
    private static int elementBuffer, indirectBuffer, dispatchBuffer, parameterBuffer;
    private static int program, drawFramebuffer;
    private static final int[] VIEWPORT = new int[4];
    private static final float[] CLEAR_COLOUR = new float[4];

    private static boolean depthTest, depthWrite = true, stencilTest, cullFace;
    private static int depthFunc = GL_LESS, frontFace = GL_CCW, colourMask = 0xF;
    private static int stencilFunc = GL_ALWAYS, stencilRef, stencilCompareMask = 0xFF, stencilWriteMask = 0xFF;
    private static int stencilFail = GL_KEEP, stencilDepthFail = GL_KEEP, stencilPass = GL_KEEP;
    private static final boolean[] BLEND = new boolean[8];
    private static final int[][] BLEND_FUNC = new int[8][];

    private static VkCommandBuffer commands;
    private static VulkanFramebuffer pass;
    private static boolean pendingWork;
    private static final List<Access> TRANSFERS = new ArrayList<>();
    private static long descriptorPool;
    private static final List<Long> USED_POOLS = new ArrayList<>();
    private static final ArrayDeque<Long> FREE_POOLS = new ArrayDeque<>();
    private static final VulkanBuffer EMPTY_BUFFER = new VulkanBuffer();
    private static final VulkanTexture[] EMPTY_TEXTURES = new VulkanTexture[7];

    static {
        for (int i = 0; i < MAX_BINDINGS; i++) {
            UNIFORM_BUFFERS[i] = new BufferRange();
            STORAGE_BUFFERS[i] = new BufferRange();
        }
        glBlendFuncSeparate(GL_ONE, GL_ZERO, GL_ONE, GL_ZERO);
        try (var stack = MemoryStack.stackPush()) {
            var properties = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(VK.getPhysicalDevice(), properties);
            var limits = properties.limits();
            VENDOR = properties.vendorID();
            SUPPORTED = limits.maxComputeWorkGroupInvocations() >= 256 && limits.maxComputeWorkGroupSize(0) >= 256 && limits.maxPerStageDescriptorStorageBuffers() >= 8 && limits.maxImageDimension2D() >= 12288;
            MAX_STORAGE_RANGE = Integer.toUnsignedLong(limits.maxStorageBufferRange());
            MAX_UNIFORM_RANGE = Integer.toUnsignedLong(limits.maxUniformBufferRange());
            STORAGE_ALIGNMENT = (int) limits.minStorageBufferOffsetAlignment();
            TIMESTAMP_PERIOD = limits.timestampPeriod();
            var memory = VkPhysicalDeviceMemoryProperties.calloc(stack);
            vkGetPhysicalDeviceMemoryProperties(VK.getPhysicalDevice(), memory);
            int heap = 0;
            long heapSize = 0;
            for (int i = 0; i < memory.memoryHeapCount(); i++) {
                if ((memory.memoryHeaps(i).flags() & VK_MEMORY_HEAP_DEVICE_LOCAL_BIT) != 0 && memory.memoryHeaps(i).size() > heapSize) {
                    heap = i;
                    heapSize = memory.memoryHeaps(i).size();
                }
            }
            HEAP = heap;
            DEDICATED_MEMORY = heapSize;
            var pointer = stack.mallocLong(1);
            check(vkCreateQueryPool(VK, VkQueryPoolCreateInfo.calloc(stack).sType$Default().queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(QUERY_COUNT), null, pointer));
            QUERIES = pointer.get(0);
            for (int i = QUERY_COUNT; i > 0; i--) {
                FREE_QUERIES.add(i);
            }
        }
        createBuffer(EMPTY_BUFFER, 256, false);
        vkCmdFillBuffer(commands(), EMPTY_BUFFER.handle, 0, VK_WHOLE_SIZE, 0);
        barrier();
        emptyTexture(VK_IMAGE_VIEW_TYPE_2D);
    }

    static void check(int result) {
        VulkanUtils.crashIfFailure(DEVICE, result, "Voxy vulkan call failed");
    }

    public static long freeDedicatedMemory() {
        try (var stack = MemoryStack.stackPush()) {
            var budgets = VmaBudget.calloc(VK_MAX_MEMORY_HEAPS, stack);
            Vma.vmaGetHeapBudgets(DEVICE.vma(), budgets);
            return Math.max(budgets.get(HEAP).budget() - budgets.get(HEAP).usage(), 0) & ~1023L;
        }
    }

    private static VkCommandBuffer commands() {
        if (commands == null) {
            commands = ENCODER.allocateAndBeginTransientCommandBuffer();
            barrier();
        }
        return commands;
    }

    public static void flush() {
        if (commands == null) {
            return;
        }
        endPass();
        barrier();
        check(vkEndCommandBuffer(commands));
        ENCODER.execute(commands);
        commands = null;
        if (descriptorPool != 0) {
            USED_POOLS.add(descriptorPool);
            descriptorPool = 0;
        }
        var pools = List.copyOf(USED_POOLS);
        USED_POOLS.clear();
        ENCODER.queueForDestroy(() -> {
            for (long used : pools) {
                check(vkResetDescriptorPool(VK, used, 0));
                FREE_POOLS.add(used);
            }
        });
    }

    public static void close() {
        flush();
        BUFFERS.keySet().removeAll(EXTERNAL_BUFFERS.values());
        List.copyOf(BUFFERS.keySet()).forEach(VulkanGL::glDeleteBuffers);
        List.copyOf(TEXTURES.keySet()).forEach(VulkanGL::glDeleteTextures);
        List.copyOf(FRAMEBUFFERS.keySet()).forEach(VulkanGL::glDeleteFramebuffers);
        List.copyOf(PROGRAMS.keySet()).forEach(VulkanGL::glDeleteProgram);
        ENCODER.queueForDestroy(() -> {
            destroyBuffer(EMPTY_BUFFER);
            for (var texture : EMPTY_TEXTURES) {
                if (texture != null) {
                    texture.destroy();
                }
            }
            FREE_POOLS.forEach(pool -> vkDestroyDescriptorPool(VK, pool, null));
            VulkanSampler.CACHE.values().forEach(sampler -> vkDestroySampler(VK, sampler, null));
            VulkanFramebuffer.RENDER_PASSES.values().forEach(renderPass -> vkDestroyRenderPass(VK, renderPass, null));
            vkDestroyQueryPool(VK, QUERIES, null);
        });
    }

    private static void barrier() {
        try (var stack = MemoryStack.stackPush()) {
            var barrier = VkMemoryBarrier2.calloc(1, stack).sType$Default()
                    .srcStageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT_KHR | VK_PIPELINE_STAGE_2_HOST_BIT_KHR).srcAccessMask(WHOLE_ACCESS)
                    .dstStageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT_KHR | VK_PIPELINE_STAGE_2_HOST_BIT_KHR).dstAccessMask(WHOLE_ACCESS);
            vkCmdPipelineBarrier2KHR(commands, VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(barrier));
        }
        pendingWork = false;
        TRANSFERS.clear();
    }

    private static void endPass() {
        if (pass != null) {
            vkCmdEndRenderPass(commands);
            pass = null;
        }
    }

    private static VkCommandBuffer beginWork() {
        var cmd = commands();
        endPass();
        if (pendingWork) {
            barrier();
        }
        pendingWork = true;
        return cmd;
    }

    private static VkCommandBuffer beginTransfer(Access... accesses) {
        var cmd = commands();
        endPass();
        if (pendingWork && (TRANSFERS.isEmpty() || TRANSFERS.size() >= 64 || Arrays.stream(accesses).anyMatch(access -> TRANSFERS.stream().anyMatch(access::conflicts)))) {
            barrier();
        }
        TRANSFERS.addAll(Arrays.asList(accesses));
        pendingWork = true;
        return cmd;
    }

    private static void createBuffer(VulkanBuffer buffer, long size, boolean mapped) {
        try (var stack = MemoryStack.stackPush()) {
            var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(Math.max(size + 3 & ~3L, 4)).sharingMode(VK_SHARING_MODE_EXCLUSIVE)
                    .usage(VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT);
            var allocationInfo = VmaAllocationCreateInfo.calloc(stack).usage(mapped ? Vma.VMA_MEMORY_USAGE_AUTO_PREFER_HOST : Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
            if (mapped) {
                allocationInfo.flags(Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT | Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT).requiredFlags(VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            }
            var handle = stack.mallocLong(1);
            var allocation = stack.mallocPointer(1);
            var result = VmaAllocationInfo.calloc(stack);
            VulkanUtils.crashIfFailure(DEVICE, Vma.vmaCreateBuffer(DEVICE.vma(), info, allocationInfo, handle, allocation, result), "Failed to allocate buffer of size " + size);
            buffer.handle = handle.get(0);
            buffer.allocation = allocation.get(0);
            buffer.mapped = result.pMappedData();
            buffer.size = size;
        }
    }

    private static void destroyBuffer(VulkanBuffer buffer) {
        Vma.vmaDestroyBuffer(DEVICE.vma(), buffer.handle, buffer.allocation);
    }

    static void destroyImage(long image, long allocation) {
        Vma.vmaDestroyImage(DEVICE.vma(), image, allocation);
    }

    private static GpuBufferSlice uploadTransient(long data, long size) {
        return ENCODER.transientMemory().uploadStaging(MemoryUtil.memByteBuffer(data, (int) size), 256, GpuBuffer.USAGE_COPY_SRC | GpuBuffer.USAGE_UNIFORM);
    }

    private static long handle(GpuBufferSlice slice) {
        return ((VulkanGpuBuffer) slice.buffer()).vkBuffer();
    }

    public static int glCreateBuffers() {
        return BUFFERS.add(new VulkanBuffer());
    }

    public static void glNamedBufferStorage(int buffer, long size, int flags) {
        createBuffer(BUFFERS.get(buffer), size, (flags & (GL_MAP_READ_BIT | GL_MAP_WRITE_BIT)) != 0);
    }

    public static void glNamedBufferStorage(int buffer, long size, long data, int flags) {
        glNamedBufferStorage(buffer, size, flags);
        if (data != 0) {
            var staging = uploadTransient(data, size);
            copy(handle(staging), BUFFERS.get(buffer).handle, staging.offset(), 0, size);
        }
    }

    public static long glMapNamedBufferRange(int buffer, long offset, long length, int access) {
        return BUFFERS.get(buffer).mapped + offset;
    }

    public static void glDeleteBuffers(int buffer) {
        var removed = BUFFERS.remove(buffer);
        if (removed != null) {
            for (int i = 0; i < MAX_BINDINGS; i++) {
                UNIFORM_BUFFERS[i].id = UNIFORM_BUFFERS[i].id == buffer ? 0 : UNIFORM_BUFFERS[i].id;
                STORAGE_BUFFERS[i].id = STORAGE_BUFFERS[i].id == buffer ? 0 : STORAGE_BUFFERS[i].id;
            }
            ENCODER.queueForDestroy(() -> destroyBuffer(removed));
        }
    }

    public static void glClearNamedBufferData(int buffer, int internalFormat, int format, int type, long data) {
        glClearNamedBufferSubData(buffer, internalFormat, 0, BUFFERS.get(buffer).size, format, type, data);
    }

    public static void glClearNamedBufferSubData(int buffer, int internalFormat, long offset, long size, int format, int type, long data) {
        if (data != 0 && internalFormat != GL_R32UI) {
            throw new IllegalArgumentException("Unsupported buffer clear format " + internalFormat);
        }
        var target = BUFFERS.get(buffer);
        long aligned = offset + size == target.size ? size + 3 & ~3L : size;
        if (aligned != 0) {
            vkCmdFillBuffer(beginTransfer(new Access(target.handle, offset, offset + aligned, 0, 1, true)), target.handle, offset, aligned, data == 0 ? 0 : MemoryUtil.memGetInt(data));
        }
    }

    public static void glCopyNamedBufferSubData(int readBuffer, int writeBuffer, long readOffset, long writeOffset, long size) {
        if (writeOffset + size > BUFFERS.get(writeBuffer).size) {
            Logger.error("Dropped copy past the end of a buffer: " + writeOffset + "+" + size + " > " + BUFFERS.get(writeBuffer).size);
        } else if (size != 0) {
            copy(BUFFERS.get(readBuffer).handle, BUFFERS.get(writeBuffer).handle, readOffset, writeOffset, size);
        }
    }

    private static void copy(long source, long target, long sourceOffset, long targetOffset, long size) {
        var cmd = beginTransfer(new Access(source, sourceOffset, sourceOffset + size, 0, 1, false), new Access(target, targetOffset, targetOffset + size, 0, 1, true));
        try (var stack = MemoryStack.stackPush()) {
            vkCmdCopyBuffer(cmd, source, target, VkBufferCopy.calloc(1, stack).srcOffset(sourceOffset).dstOffset(targetOffset).size(size));
        }
    }

    public static void glBindBuffer(int target, int buffer) {
        switch (target) {
            case GL_ELEMENT_ARRAY_BUFFER -> elementBuffer = buffer;
            case GL_DRAW_INDIRECT_BUFFER -> indirectBuffer = buffer;
            case GL_DISPATCH_INDIRECT_BUFFER -> dispatchBuffer = buffer;
            case GL_PARAMETER_BUFFER -> parameterBuffer = buffer;
            default -> throw new IllegalArgumentException("Unsupported buffer target " + target);
        }
    }

    public static void glBindBufferBase(int target, int index, int buffer) {
        var bound = BUFFERS.get(buffer);
        glBindBufferRange(target, index, bound == null ? 0 : buffer, 0, bound == null ? 0 : bound.size);
    }

    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) {
        var range = (switch (target) {
            case GL_UNIFORM_BUFFER -> UNIFORM_BUFFERS;
            case GL_SHADER_STORAGE_BUFFER -> STORAGE_BUFFERS;
            default -> throw new IllegalArgumentException("Unsupported buffer target " + target);
        })[index];
        range.id = buffer;
        range.offset = offset;
        range.size = size;
    }

    public static int glCreateTextures(int target) {
        if (target != GL_TEXTURE_2D) {
            throw new IllegalArgumentException("Unsupported texture target " + target);
        }
        return TEXTURES.add(new VulkanTexture());
    }

    public static void glTextureStorage2D(int texture, int levels, int internalFormat, int width, int height) {
        createImage(TEXTURES.get(texture), VK_IMAGE_VIEW_TYPE_2D, levels, format(internalFormat), width, height);
    }

    private static void createImage(VulkanTexture texture, int viewType, int levels, int format, int width, int height) {
        texture.viewType = viewType;
        texture.format = format;
        texture.width = width;
        texture.height = height;
        texture.levels = levels;
        texture.filterable = isFilterable(format);
        boolean depth = VulkanTexture.aspects(format) != VK_IMAGE_ASPECT_COLOR_BIT;
        int usage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        if (depth) {
            usage |= VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
        } else {
            int features = features(format);
            usage |= (features & VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT) != 0 ? VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT : 0;
            usage |= (features & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT) != 0 ? VK_IMAGE_USAGE_STORAGE_BIT : 0;
        }
        try (var stack = MemoryStack.stackPush()) {
            boolean cube = viewType == VK_IMAGE_VIEW_TYPE_CUBE || viewType == VK_IMAGE_VIEW_TYPE_CUBE_ARRAY;
            var info = VkImageCreateInfo.calloc(stack).sType$Default()
                    .imageType(viewType == VK_IMAGE_VIEW_TYPE_3D ? VK_IMAGE_TYPE_3D : viewType == VK_IMAGE_VIEW_TYPE_1D || viewType == VK_IMAGE_VIEW_TYPE_1D_ARRAY ? VK_IMAGE_TYPE_1D : VK_IMAGE_TYPE_2D)
                    .flags(cube ? VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT : 0)
                    .format(format).mipLevels(levels).arrayLayers(cube ? 6 : 1).samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL).usage(usage);
            info.extent().set(width, height, 1);
            var image = stack.mallocLong(1);
            var allocation = stack.mallocPointer(1);
            check(Vma.vmaCreateImage(DEVICE.vma(), info, VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), image, allocation, null));
            texture.image = image.get(0);
            texture.allocation = allocation.get(0);
            var cmd = commands();
            endPass();
            var barrier = VkImageMemoryBarrier.calloc(1, stack).sType$Default().image(texture.image)
                    .oldLayout(VK_IMAGE_LAYOUT_UNDEFINED).newLayout(VK_IMAGE_LAYOUT_GENERAL)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .dstAccessMask(VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT);
            VulkanTexture.range(barrier.get(0).subresourceRange(), VulkanTexture.aspects(format), 0, levels);
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, null, null, barrier);
        }
    }

    static boolean isFilterable(int format) {
        return (features(format) & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
    }

    private static int features(int format) {
        try (var stack = MemoryStack.stackPush()) {
            var properties = VkFormatProperties.calloc(stack);
            vkGetPhysicalDeviceFormatProperties(VK.getPhysicalDevice(), format, properties);
            return properties.optimalTilingFeatures();
        }
    }

    private static int format(int internalFormat) {
        return switch (internalFormat) {
            case GL_RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case GL_DEPTH_COMPONENT24 -> depthFormat(VK_FORMAT_X8_D24_UNORM_PACK32, VK_FORMAT_D32_SFLOAT);
            case GL_DEPTH24_STENCIL8 -> depthFormat(VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D32_SFLOAT_S8_UINT);
            default -> throw new IllegalArgumentException("Unsupported texture format " + internalFormat);
        };
    }

    private static int depthFormat(int preferred, int fallback) {
        return (features(preferred) & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) != 0 ? preferred : fallback;
    }

    public static void glTextureSubImage2D(int texture, int level, int x, int y, int width, int height, int format, int type, long pixels) {
        if (format != GL_RGBA || type != GL_UNSIGNED_BYTE) {
            throw new IllegalArgumentException("Unsupported upload format " + format + ", " + type);
        }
        var target = TEXTURES.get(texture);
        var staging = uploadTransient(pixels, 4L * width * height);
        var cmd = beginTransfer(new Access(target.image + level, x, x + width, y, y + height, true));
        try (var stack = MemoryStack.stackPush()) {
            var region = VkBufferImageCopy.calloc(1, stack).bufferOffset(staging.offset());
            region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
            region.imageOffset().set(x, y, 0);
            region.imageExtent().set(width, height, 1);
            vkCmdCopyBufferToImage(cmd, handle(staging), target.image, VK_IMAGE_LAYOUT_GENERAL, region);
        }
    }

    public static void glClearTexImage(int texture, int level, int format, int type, long data) {
        if (data != 0) {
            throw new IllegalArgumentException("Unsupported texture clear value");
        }
        clearImage(TEXTURES.get(texture), level);
    }

    private static void clearImage(VulkanTexture target, int level) {
        var cmd = beginTransfer(new Access(target.image + level, 0, target.width, 0, target.height, true));
        try (var stack = MemoryStack.stackPush()) {
            var range = VkImageSubresourceRange.calloc(1, stack);
            VulkanTexture.range(range.get(0), VulkanTexture.aspects(target.format), level, 1);
            if (VulkanTexture.aspects(target.format) == VK_IMAGE_ASPECT_COLOR_BIT) {
                vkCmdClearColorImage(cmd, target.image, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack), range);
            } else {
                vkCmdClearDepthStencilImage(cmd, target.image, VK_IMAGE_LAYOUT_GENERAL, VkClearDepthStencilValue.calloc(stack), range);
            }
        }
    }

    public static void glTextureParameteri(int texture, int name, int value) {
        glTextureParameterf(texture, name, value);
    }

    public static void glTextureParameterf(int texture, int name, float value) {
        var target = TEXTURES.get(texture);
        switch (name) {
            case GL_TEXTURE_BASE_LEVEL -> target.baseLevel = (int) value;
            case GL_TEXTURE_MAX_LEVEL -> target.maxLevel = (int) value;
            case GL_DEPTH_STENCIL_TEXTURE_MODE -> {
                if (value != GL_DEPTH_COMPONENT) {
                    throw new IllegalArgumentException("Unsupported depth stencil texture mode " + value);
                }
            }
            default -> target.parameters.set(name, value);
        }
    }

    public static int glGetTextureLevelParameteri(int texture, int level, int name) {
        var target = TEXTURES.get(texture);
        return switch (name) {
            case GL_TEXTURE_WIDTH -> Math.max(target.width >> level, 1);
            case GL_TEXTURE_HEIGHT -> Math.max(target.height >> level, 1);
            default -> throw new IllegalArgumentException("Unsupported texture query " + name);
        };
    }

    public static void glDeleteTextures(int texture) {
        var removed = TEXTURES.remove(texture);
        if (removed != null) {
            unbind(TEXTURE_UNITS, texture);
            for (int i = 0; i < MAX_BINDINGS; i++) {
                IMAGE_UNITS[i] = IMAGE_UNITS[i] != null && IMAGE_UNITS[i].texture == removed ? null : IMAGE_UNITS[i];
            }
            ENCODER.queueForDestroy(() -> ENCODER.queueForDestroy(removed::destroy));
        }
    }

    private static void unbind(int[] units, int id) {
        for (int i = 0; i < MAX_BINDINGS; i++) {
            units[i] = units[i] == id ? 0 : units[i];
        }
    }

    private static <T, V> int external(Reference2IntOpenHashMap<T> ids, Handles<V> handles, T key, Predicate<T> closed, Supplier<V> factory) {
        int id = ids.getInt(key);
        if (id == 0) {
            ids.reference2IntEntrySet().removeIf(entry -> {
                if (!closed.test(entry.getKey())) {
                    return false;
                }
                handles.remove(entry.getIntValue());
                return true;
            });
            id = handles.add(factory.get());
            ids.put(key, id);
        }
        return id;
    }

    public static int texture(GpuTextureView view) {
        return external(EXTERNAL_TEXTURES, TEXTURES, view, GpuTextureView::isClosed, () -> new VulkanTexture(((VulkanGpuTextureView) view).vkImageView(), VK_IMAGE_VIEW_TYPE_2D, VulkanConst.toVk(view.texture().getFormat()), view.getWidth(0), view.getHeight(0)));
    }

    public static int texture(long view, int viewType) {
        int id = EXTERNAL_VIEWS.get(view);
        if (id == 0 || TEXTURES.get(id).viewType != viewType) {
            TEXTURES.remove(id);
            id = TEXTURES.add(new VulkanTexture(view, viewType, VK_FORMAT_R8G8B8A8_UNORM, 0, 0));
            EXTERNAL_VIEWS.put(view, id);
        }
        return id;
    }

    public static int sampler(GpuSampler sampler) {
        return external(EXTERNAL_SAMPLERS, SAMPLERS, sampler, GpuSampler::isClosed, () -> new VulkanSampler(((VulkanGpuSampler) sampler).vkSampler()));
    }

    public static int buffer(GpuBuffer buffer) {
        return external(EXTERNAL_BUFFERS, BUFFERS, buffer, GpuBuffer::isClosed, () -> {
            var external = new VulkanBuffer();
            external.handle = ((VulkanGpuBuffer) buffer).vkBuffer();
            external.size = buffer.size();
            return external;
        });
    }

    public static long view(int texture) {
        return (texture == 0 ? emptyTexture(VK_IMAGE_VIEW_TYPE_2D) : TEXTURES.get(texture)).sampledView();
    }

    public static void glBindTextureUnit(int unit, int texture) {
        TEXTURE_UNITS[unit] = texture;
    }

    public static void glBindImageTexture(int unit, int texture, int level, boolean layered, int layer, int access, int format) {
        IMAGE_UNITS[unit] = texture == 0 ? null : new ImageBinding(TEXTURES.get(texture), level);
    }

    public static int glGenSamplers() {
        return SAMPLERS.add(new VulkanSampler());
    }

    public static void glSamplerParameteri(int sampler, int name, int value) {
        SAMPLERS.get(sampler).set(name, value);
    }

    public static void glDeleteSamplers(int sampler) {
        SAMPLERS.remove(sampler);
        unbind(SAMPLER_UNITS, sampler);
    }

    public static void glBindSampler(int unit, int sampler) {
        SAMPLER_UNITS[unit] = sampler;
    }

    public static int glCreateFramebuffers() {
        return FRAMEBUFFERS.add(new VulkanFramebuffer());
    }

    public static void glNamedFramebufferTexture(int framebuffer, int attachment, int texture, int level) {
        FRAMEBUFFERS.get(framebuffer).attach(attachment, TEXTURES.get(texture), level);
    }

    public static void glNamedFramebufferDrawBuffer(int framebuffer, int buffer) {
        glNamedFramebufferDrawBuffers(framebuffer, buffer == GL_NONE ? new int[0] : new int[]{buffer});
    }

    public static void glNamedFramebufferDrawBuffers(int framebuffer, int[] buffers) {
        FRAMEBUFFERS.get(framebuffer).setDrawBuffers(buffers);
    }

    public static void glDeleteFramebuffers(int framebuffer) {
        var removed = FRAMEBUFFERS.remove(framebuffer);
        if (removed != null) {
            if (removed == pass) {
                endPass();
            }
            drawFramebuffer = drawFramebuffer == framebuffer ? 0 : drawFramebuffer;
            removed.retire();
        }
    }

    public static void glBindFramebuffer(int target, int framebuffer) {
        drawFramebuffer = framebuffer;
    }

    private static VkCommandBuffer beginDraw(VulkanFramebuffer framebuffer) {
        var cmd = commands();
        if (pass != framebuffer || framebuffer.isChanged()) {
            endPass();
        }
        if (pass == null) {
            if (pendingWork) {
                barrier();
            }
            framebuffer.update();
            try (var stack = MemoryStack.stackPush()) {
                var info = VkRenderPassBeginInfo.calloc(stack).sType$Default().renderPass(framebuffer.renderPass).framebuffer(framebuffer.framebuffer);
                info.renderArea().extent().set(framebuffer.width, framebuffer.height);
                vkCmdBeginRenderPass(cmd, info, VK_SUBPASS_CONTENTS_INLINE);
            }
            pass = framebuffer;
        }
        pendingWork = true;
        return cmd;
    }

    public static void glClearNamedFramebufferfi(int framebuffer, int buffer, int drawBuffer, float depth, int stencil) {
        clearAttachments(FRAMEBUFFERS.get(framebuffer), VK_IMAGE_ASPECT_DEPTH_BIT | VK_IMAGE_ASPECT_STENCIL_BIT, 0, null, depth, stencil);
    }

    public static void glClearNamedFramebufferfv(int framebuffer, int buffer, int drawBuffer, long value) {
        if (buffer != GL_DEPTH) {
            throw new IllegalArgumentException("Unsupported float clear of " + buffer);
        }
        clearAttachments(FRAMEBUFFERS.get(framebuffer), VK_IMAGE_ASPECT_DEPTH_BIT, 0, null, MemoryUtil.memGetFloat(value), 0);
    }

    public static void glClearNamedFramebufferiv(int framebuffer, int buffer, int drawBuffer, long value) {
        if (buffer != GL_STENCIL) {
            throw new IllegalArgumentException("Unsupported integer clear of " + buffer);
        }
        clearAttachments(FRAMEBUFFERS.get(framebuffer), VK_IMAGE_ASPECT_STENCIL_BIT, 0, null, 0, MemoryUtil.memGetInt(value));
    }

    public static void glBlitNamedFramebuffer(int readFramebuffer, int drawFramebuffer, int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        var source = FRAMEBUFFERS.get(readFramebuffer).depth();
        var target = FRAMEBUFFERS.get(drawFramebuffer).depth();
        if (mask != (GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT) || srcX1 != dstX1 || srcY1 != dstY1 || (srcX0 | srcY0 | dstX0 | dstY0) != 0 || source.format != target.format) {
            throw new IllegalArgumentException("Unsupported framebuffer blit");
        }
        var cmd = beginWork();
        try (var stack = MemoryStack.stackPush()) {
            var region = VkImageCopy.calloc(1, stack);
            region.srcSubresource().aspectMask(VulkanTexture.aspects(source.format)).layerCount(1);
            region.dstSubresource().set(region.srcSubresource());
            region.extent().set(srcX1, srcY1, 1);
            vkCmdCopyImage(cmd, source.image, VK_IMAGE_LAYOUT_GENERAL, target.image, VK_IMAGE_LAYOUT_GENERAL, region);
        }
    }

    public static void glClearColor(float red, float green, float blue, float alpha) {
        CLEAR_COLOUR[0] = red;
        CLEAR_COLOUR[1] = green;
        CLEAR_COLOUR[2] = blue;
        CLEAR_COLOUR[3] = alpha;
    }

    public static void glClear(int mask) {
        if (mask != GL_COLOR_BUFFER_BIT) {
            throw new IllegalArgumentException("Unsupported clear mask " + mask);
        }
        var framebuffer = FRAMEBUFFERS.get(drawFramebuffer);
        for (int i = 0; i < framebuffer.colourCount(); i++) {
            if (framebuffer.colour(i) != null) {
                clearAttachments(framebuffer, VK_IMAGE_ASPECT_COLOR_BIT, i, CLEAR_COLOUR, 0, 0);
            }
        }
    }

    private static void clearAttachments(VulkanFramebuffer framebuffer, int aspects, int index, float[] colour, float depth, int stencil) {
        var cmd = beginDraw(framebuffer);
        try (var stack = MemoryStack.stackPush()) {
            var clear = VkClearAttachment.calloc(1, stack).aspectMask(colour == null ? aspects & VulkanTexture.aspects(framebuffer.depth().format) : aspects).colorAttachment(index);
            if (colour == null) {
                clear.clearValue().depthStencil().set(depth, stencil);
            } else {
                clear.clearValue().color().float32(stack.floats(colour));
            }
            var rect = VkClearRect.calloc(1, stack).layerCount(1);
            rect.rect().extent().set(framebuffer.width, framebuffer.height);
            vkCmdClearAttachments(cmd, clear, rect);
        }
    }

    public static int createProgram(Map<ShaderType, String> sources) {
        return PROGRAMS.add(new VulkanProgram(sources));
    }

    public static void glUseProgram(int id) {
        program = id;
    }

    public static void glDeleteProgram(int id) {
        var removed = PROGRAMS.remove(id);
        if (removed != null) {
            ENCODER.queueForDestroy(removed::destroy);
        }
    }

    public static void glUniform1i(int location, int x) {
        glUniform1ui(location, x);
    }

    public static void glUniform1ui(int location, int x) {
        PROGRAMS.get(program).writeUniform(location, address -> MemoryUtil.memPutInt(address, x));
    }

    public static void glUniform2f(int location, float x, float y) {
        PROGRAMS.get(program).writeUniform(location, address -> {
            MemoryUtil.memPutFloat(address, x);
            MemoryUtil.memPutFloat(address + 4, y);
        });
    }

    public static void glUniform4f(int location, float x, float y, float z, float w) {
        PROGRAMS.get(program).writeUniform(location, address -> {
            MemoryUtil.memPutFloat(address, x);
            MemoryUtil.memPutFloat(address + 4, y);
            MemoryUtil.memPutFloat(address + 8, z);
            MemoryUtil.memPutFloat(address + 12, w);
        });
    }

    public static void glUniformMatrix4fv(int location, int count, boolean transpose, long value) {
        if (count != 1 || transpose) {
            throw new IllegalArgumentException("Unsupported matrix upload");
        }
        PROGRAMS.get(program).writeUniform(location, address -> MemoryUtil.memCopy(value, address, 64));
    }

    public static void glEnable(int target) {
        setEnabled(target, true);
    }

    public static void glDisable(int target) {
        setEnabled(target, false);
    }

    private static void setEnabled(int target, boolean enabled) {
        switch (target) {
            case GL_DEPTH_TEST -> depthTest = enabled;
            case GL_STENCIL_TEST -> stencilTest = enabled;
            case GL_CULL_FACE -> cullFace = enabled;
            case GL_BLEND -> Arrays.fill(BLEND, enabled);
            default -> throw new IllegalArgumentException("Unsupported state " + target);
        }
    }

    public static void glEnablei(int target, int index) {
        BLEND[index] = true;
    }

    public static void glDisablei(int target, int index) {
        BLEND[index] = false;
    }

    public static void glDepthFunc(int func) {
        depthFunc = func;
    }

    public static void glDepthMask(boolean flag) {
        depthWrite = flag;
    }

    public static void glStencilFunc(int func, int ref, int mask) {
        stencilFunc = func;
        stencilRef = ref;
        stencilCompareMask = mask;
    }

    public static void glStencilOp(int fail, int depthFail, int depthPass) {
        stencilFail = fail;
        stencilDepthFail = depthFail;
        stencilPass = depthPass;
    }

    public static void glStencilMask(int mask) {
        stencilWriteMask = mask;
    }

    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        colourMask = (red ? 1 : 0) | (green ? 2 : 0) | (blue ? 4 : 0) | (alpha ? 8 : 0);
    }

    public static void glBlendFuncSeparate(int srcColour, int dstColour, int srcAlpha, int dstAlpha) {
        Arrays.fill(BLEND_FUNC, new int[]{srcColour, dstColour, srcAlpha, dstAlpha});
    }

    public static void glBlendFuncSeparateiARB(int buffer, int srcColour, int dstColour, int srcAlpha, int dstAlpha) {
        BLEND_FUNC[buffer] = new int[]{srcColour, dstColour, srcAlpha, dstAlpha};
    }

    public static void glFrontFace(int dir) {
        frontFace = dir;
    }

    public static void glViewport(int x, int y, int width, int height) {
        VIEWPORT[0] = x;
        VIEWPORT[1] = y;
        VIEWPORT[2] = width;
        VIEWPORT[3] = height;
    }

    private static int stencilOp(int op) {
        return switch (op) {
            case GL_KEEP -> VK_STENCIL_OP_KEEP;
            case GL_REPLACE -> VK_STENCIL_OP_REPLACE;
            default -> throw new IllegalArgumentException("Unsupported stencil operation " + op);
        };
    }

    private static int blendFactor(int factor) {
        return switch (factor) {
            case GL_ZERO -> VK_BLEND_FACTOR_ZERO;
            case GL_ONE -> VK_BLEND_FACTOR_ONE;
            case GL_SRC_COLOR -> VK_BLEND_FACTOR_SRC_COLOR;
            case GL_ONE_MINUS_SRC_COLOR -> VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
            case GL_DST_COLOR -> VK_BLEND_FACTOR_DST_COLOR;
            case GL_ONE_MINUS_DST_COLOR -> VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
            case GL_SRC_ALPHA -> VK_BLEND_FACTOR_SRC_ALPHA;
            case GL_ONE_MINUS_SRC_ALPHA -> VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
            case GL_DST_ALPHA -> VK_BLEND_FACTOR_DST_ALPHA;
            case GL_ONE_MINUS_DST_ALPHA -> VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
            case GL_SRC_ALPHA_SATURATE -> VK_BLEND_FACTOR_SRC_ALPHA_SATURATE;
            default -> throw new IllegalArgumentException("Unsupported blend factor " + factor);
        };
    }

    private static int topology(int mode) {
        return switch (mode) {
            case GL_TRIANGLES -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            case GL_TRIANGLE_FAN -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN;
            default -> throw new IllegalArgumentException("Unsupported draw mode " + mode);
        };
    }

    private static VkCommandBuffer prepareDraw(int mode) {
        var framebuffer = FRAMEBUFFERS.get(drawFramebuffer);
        var current = PROGRAMS.get(program);
        long descriptors = createDescriptors(current);
        var cmd = beginDraw(framebuffer);
        boolean depth = depthTest && framebuffer.depth() != null;
        var stencil = !stencilTest || framebuffer.depth() == null || !VulkanTexture.hasStencil(framebuffer.depth().format) ? null :
                new VulkanProgram.Stencil(stencilFunc - GL_NEVER, stencilOp(stencilFail), stencilOp(stencilDepthFail), stencilOp(stencilPass), stencilCompareMask, stencilWriteMask);
        var blend = new ArrayList<VulkanProgram.Blend>();
        for (int i = 0; i < framebuffer.colourCount(); i++) {
            var func = BLEND_FUNC[i];
            blend.add(new VulkanProgram.Blend(BLEND[i], blendFactor(func[0]), blendFactor(func[1]), blendFactor(func[2]), blendFactor(func[3]), colourMask));
        }
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, current.pipeline(new VulkanProgram.PipelineKey(framebuffer.renderPass, topology(mode), cullFace,
                frontFace == GL_CCW ? VK_FRONT_FACE_CLOCKWISE : VK_FRONT_FACE_COUNTER_CLOCKWISE, depth, depth && depthWrite, depthFunc - GL_NEVER, stencil, blend)));
        try (var stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, current.layout, 0, stack.longs(descriptors), null);
            vkCmdSetViewport(cmd, 0, VkViewport.calloc(1, stack).x(VIEWPORT[0]).y(VIEWPORT[1]).width(VIEWPORT[2]).height(VIEWPORT[3]).maxDepth(1));
            var scissor = VkRect2D.calloc(1, stack);
            scissor.extent().set(framebuffer.width, framebuffer.height);
            vkCmdSetScissor(cmd, 0, scissor);
        }
        vkCmdSetStencilReference(cmd, VK_STENCIL_FACE_FRONT_AND_BACK, stencilRef);
        return cmd;
    }

    private static VkCommandBuffer prepareIndexedDraw(int mode, int type, long indices) {
        if (type == GL_UNSIGNED_INT || indices != 0) {
            throw new IllegalArgumentException("Unsupported index layout");
        }
        var cmd = prepareDraw(mode);
        vkCmdBindIndexBuffer(cmd, BUFFERS.get(elementBuffer).handle, 0, VK_INDEX_TYPE_UINT16);
        return cmd;
    }

    public static void glDrawArrays(int mode, int first, int count) {
        vkCmdDraw(prepareDraw(mode), count, 1, first, 0);
    }

    public static void glDrawElementsInstancedBaseInstance(int mode, int count, int type, long indices, int instances, int baseInstance) {
        vkCmdDrawIndexed(prepareIndexedDraw(mode, type, indices), count, instances, 0, 0, baseInstance);
    }

    public static void glDrawElementsIndirect(int mode, int type, long indirect) {
        vkCmdDrawIndexedIndirect(prepareIndexedDraw(mode, type, 0), BUFFERS.get(indirectBuffer).handle, indirect, 1, 20);
    }

    public static void glMultiDrawElementsIndirectCountARB(int mode, int type, long indirect, long drawCount, int maxDrawCount, int stride) {
        vkCmdDrawIndexedIndirectCount(prepareIndexedDraw(mode, type, 0), BUFFERS.get(indirectBuffer).handle, indirect, BUFFERS.get(parameterBuffer).handle, drawCount, maxDrawCount, stride == 0 ? 20 : stride);
    }

    private static VkCommandBuffer prepareDispatch() {
        var current = PROGRAMS.get(program);
        long descriptors = createDescriptors(current);
        var cmd = beginWork();
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, current.computePipeline);
        try (var stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, current.layout, 0, stack.longs(descriptors), null);
        }
        return cmd;
    }

    public static void glDispatchCompute(int x, int y, int z) {
        vkCmdDispatch(prepareDispatch(), x, y, z);
    }

    public static void glDispatchComputeIndirect(long indirect) {
        vkCmdDispatchIndirect(prepareDispatch(), BUFFERS.get(dispatchBuffer).handle, indirect);
    }

    private static long createDescriptors(VulkanProgram current) {
        try (var stack = MemoryStack.stackPush()) {
            var pointer = stack.mallocLong(1);
            var allocate = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(current.setLayout));
            if (descriptorPool == 0 || vkAllocateDescriptorSets(VK, allocate.descriptorPool(descriptorPool), pointer) != VK_SUCCESS) {
                if (descriptorPool != 0) {
                    USED_POOLS.add(descriptorPool);
                }
                descriptorPool = FREE_POOLS.isEmpty() ? createDescriptorPool() : FREE_POOLS.pop();
                check(vkAllocateDescriptorSets(VK, allocate.descriptorPool(descriptorPool), pointer));
            }
            long set = pointer.get(0);
            var writes = VkWriteDescriptorSet.calloc(current.bindings.length, stack);
            for (int i = 0; i < current.bindings.length; i++) {
                var binding = current.bindings[i];
                var write = writes.get(i).sType$Default().dstSet(set).dstBinding(i).descriptorCount(1).descriptorType(VulkanProgram.descriptorType(binding.kind()));
                switch (binding.kind()) {
                    case null -> {}
                    case UNIFORM_BUFFER -> write.pBufferInfo(bufferInfo(stack, UNIFORM_BUFFERS[binding.slot()], MAX_UNIFORM_RANGE));
                    case STORAGE_BUFFER -> write.pBufferInfo(bufferInfo(stack, STORAGE_BUFFERS[binding.slot()], MAX_STORAGE_RANGE));
                    case TEXTURE -> {
                        var texture = TEXTURES.get(TEXTURE_UNITS[binding.slot()]);
                        if (texture == null || texture.viewType != binding.viewType()) {
                            texture = emptyTexture(binding.viewType());
                        }
                        var sampler = SAMPLERS.get(SAMPLER_UNITS[binding.slot()]);
                        write.pImageInfo(VkDescriptorImageInfo.calloc(1, stack).imageView(texture.sampledView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL).sampler((sampler == null ? texture.parameters : sampler).handle(texture.filterable)));
                    }
                    case IMAGE -> {
                        var image = IMAGE_UNITS[binding.slot()];
                        write.pImageInfo(VkDescriptorImageInfo.calloc(1, stack).imageLayout(VK_IMAGE_LAYOUT_GENERAL)
                                .imageView(image == null ? emptyTexture(binding.viewType()).sampledView() : image.texture.attachmentView(image.level)));
                    }
                }
            }
            if (current.uniformSize != 0) {
                var uniforms = uploadTransient(current.uniformData, current.uniformSize);
                for (var block : current.defaultBlocks) {
                    writes.get(block.binding()).pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(handle(uniforms)).offset(uniforms.offset() + block.offset()).range(block.size()));
                }
            }
            vkUpdateDescriptorSets(VK, writes, null);
            return set;
        }
    }

    private static VkDescriptorBufferInfo.Buffer bufferInfo(MemoryStack stack, BufferRange range, long limit) {
        var buffer = BUFFERS.get(range.id);
        if (buffer == null) {
            return VkDescriptorBufferInfo.calloc(1, stack).buffer(EMPTY_BUFFER.handle).range(VK_WHOLE_SIZE);
        }
        return VkDescriptorBufferInfo.calloc(1, stack).buffer(buffer.handle).offset(range.offset).range(Math.min(range.size, limit));
    }

    private static VulkanTexture emptyTexture(int viewType) {
        if (EMPTY_TEXTURES[viewType] == null) {
            var texture = new VulkanTexture();
            createImage(texture, viewType, 1, VK_FORMAT_R8G8B8A8_UNORM, 1, 1);
            clearImage(texture, 0);
            EMPTY_TEXTURES[viewType] = texture;
        }
        return EMPTY_TEXTURES[viewType];
    }

    private static long createDescriptorPool() {
        try (var stack = MemoryStack.stackPush()) {
            var sizes = VkDescriptorPoolSize.calloc(4, stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(512);
            sizes.get(1).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(2048);
            sizes.get(2).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(2048);
            sizes.get(3).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(256);
            var pointer = stack.mallocLong(1);
            check(vkCreateDescriptorPool(VK, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(256).pPoolSizes(sizes), null, pointer));
            return pointer.get(0);
        }
    }

    public static void glMemoryBarrier(int barriers) {
        endPass();
    }

    public static void glTextureBarrier() {
        endPass();
    }

    public static long glFenceSync(int condition, int flags) {
        return FENCES.add(ENCODER.createFence());
    }

    public static void glGetSynciv(long sync, int name, int count, long length, long values) {
        MemoryUtil.memPutInt(values, FENCES.get((int) sync).awaitCompletion(0) ? GL_SIGNALED : GL_UNSIGNALED);
    }

    public static void glDeleteSync(long sync) {
        FENCES.remove((int) sync).close();
    }

    public static void glFinish() {
        DEVICE.graphicsQueue().waitIdle();
    }

    public static int glGenQueries() {
        return FREE_QUERIES.popInt();
    }

    public static void glQueryCounter(int query, int target) {
        var cmd = commands();
        vkResetQueryPool(VK, QUERIES, query - 1, 1);
        vkCmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, QUERIES, query - 1);
    }

    public static int glGetQueryObjecti(int query, int name) {
        return queryResult(query) == -1 ? GL_FALSE : GL_TRUE;
    }

    public static long glGetQueryObjecti64(int query, int name) {
        return (long) (queryResult(query) * (double) TIMESTAMP_PERIOD);
    }

    private static long queryResult(int query) {
        try (var stack = MemoryStack.stackPush()) {
            var value = stack.mallocLong(1);
            return vkGetQueryPoolResults(VK, QUERIES, query - 1, 1, value, 8, VK_QUERY_RESULT_64_BIT) == VK_SUCCESS ? value.get(0) : -1;
        }
    }

    public static void glDeleteQueries(int query) {
        FREE_QUERIES.push(query);
    }

    public static int glGetInteger(int name) {
        if (name != GL_DRAW_FRAMEBUFFER_BINDING) {
            throw new IllegalArgumentException("Unsupported query " + name);
        }
        return drawFramebuffer;
    }

    public static void glGetIntegerv(int name, int[] values) {
        if (name != GL_VIEWPORT) {
            throw new IllegalArgumentException("Unsupported query " + name);
        }
        System.arraycopy(VIEWPORT, 0, values, 0, 4);
    }

    public static int glGetIntegeri(int target, int index) {
        if (target != GL_SHADER_STORAGE_BUFFER_BINDING) {
            throw new IllegalArgumentException("Unsupported query " + target);
        }
        return STORAGE_BUFFERS[index].id;
    }
}
