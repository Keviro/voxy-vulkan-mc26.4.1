package me.cortex.voxy.client.core.vk;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL46C.*;
import static org.lwjgl.vulkan.VK12.*;

final class VulkanFramebuffer {
    static final Map<List<Integer>, Long> RENDER_PASSES = new HashMap<>();

    private final VulkanTexture[] colours = new VulkanTexture[8];
    private final int[] colourLevels = new int[8];
    private int[] drawBuffers = {GL_COLOR_ATTACHMENT0};
    private VulkanTexture depth;
    private int depthLevel;
    private int boundDepthLevel;
    private boolean changed = true;
    private final Int2LongOpenHashMap framebuffers = new Int2LongOpenHashMap();
    long framebuffer;
    long renderPass;
    int width;
    int height;

    void attach(int attachment, VulkanTexture texture, int level) {
        if (attachment == GL_DEPTH_ATTACHMENT || attachment == GL_DEPTH_STENCIL_ATTACHMENT) {
            this.changed |= this.depth != texture;
            this.depth = texture;
            this.depthLevel = level;
        } else {
            int index = attachment - GL_COLOR_ATTACHMENT0;
            this.changed |= this.colours[index] != texture || this.colourLevels[index] != level;
            this.colours[index] = texture;
            this.colourLevels[index] = level;
        }
    }

    void setDrawBuffers(int... buffers) {
        this.drawBuffers = buffers.clone();
        this.changed = true;
    }

    boolean isChanged() {
        return this.changed || this.depthLevel != this.boundDepthLevel;
    }

    int colourCount() {
        return this.drawBuffers.length;
    }

    VulkanTexture colour(int index) {
        return this.drawBuffers[index] == GL_NONE ? null : this.colours[this.drawBuffers[index] - GL_COLOR_ATTACHMENT0];
    }

    VulkanTexture depth() {
        return this.depth;
    }

    void update() {
        if (!this.isChanged()) {
            return;
        }
        if (this.changed) {
            this.retire();
        }
        this.changed = false;
        this.boundDepthLevel = this.depthLevel;
        this.width = Integer.MAX_VALUE;
        this.height = Integer.MAX_VALUE;
        var formats = new ArrayList<Integer>();
        try (var stack = MemoryStack.stackPush()) {
            var views = stack.mallocLong(9);
            for (int i = 0; i < this.drawBuffers.length; i++) {
                var texture = this.colour(i);
                formats.add(texture == null ? VK_FORMAT_UNDEFINED : texture.format);
                if (texture != null) {
                    this.add(views, texture, this.colourLevels[this.drawBuffers[i] - GL_COLOR_ATTACHMENT0]);
                }
            }
            formats.add(this.depth == null ? VK_FORMAT_UNDEFINED : this.depth.format);
            if (this.depth != null) {
                this.add(views, this.depth, this.depthLevel);
            }
            this.renderPass = RENDER_PASSES.computeIfAbsent(formats, VulkanFramebuffer::createRenderPass);
            this.framebuffer = this.framebuffers.computeIfAbsent(this.depthLevel, level -> {
                var pointer = stack.mallocLong(1);
                VulkanGL.check(vkCreateFramebuffer(VulkanGL.VK, VkFramebufferCreateInfo.calloc(stack).sType$Default()
                        .renderPass(this.renderPass).pAttachments(views.flip()).width(this.width).height(this.height).layers(1), null, pointer));
                return pointer.get(0);
            });
        }
    }

    private void add(LongBuffer views, VulkanTexture texture, int level) {
        views.put(texture.attachmentView(level));
        this.width = Math.min(this.width, Math.max(texture.width >> level, 1));
        this.height = Math.min(this.height, Math.max(texture.height >> level, 1));
    }

    private static long createRenderPass(List<Integer> formats) {
        try (var stack = MemoryStack.stackPush()) {
            int colourCount = formats.size() - 1;
            var attachments = VkAttachmentDescription.calloc(formats.size(), stack);
            var colours = VkAttachmentReference.calloc(colourCount, stack);
            var depth = VkAttachmentReference.calloc(stack);
            int count = 0;
            for (int i = 0; i < formats.size(); i++) {
                var reference = i < colourCount ? colours.get(i) : depth;
                if (formats.get(i) == VK_FORMAT_UNDEFINED) {
                    reference.attachment(VK_ATTACHMENT_UNUSED);
                    continue;
                }
                attachments.get(count).format(formats.get(i)).samples(VK_SAMPLE_COUNT_1_BIT)
                        .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                        .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_LOAD).stencilStoreOp(VK_ATTACHMENT_STORE_OP_STORE)
                        .initialLayout(VK_IMAGE_LAYOUT_GENERAL).finalLayout(VK_IMAGE_LAYOUT_GENERAL);
                reference.attachment(count++).layout(VK_IMAGE_LAYOUT_GENERAL);
            }
            var subpass = VkSubpassDescription.calloc(1, stack).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(colourCount).pColorAttachments(colours).pDepthStencilAttachment(depth);
            var pointer = stack.mallocLong(1);
            VulkanGL.check(vkCreateRenderPass(VulkanGL.VK, VkRenderPassCreateInfo.calloc(stack).sType$Default().pAttachments(attachments.limit(count)).pSubpasses(subpass), null, pointer));
            return pointer.get(0);
        }
    }

    void retire() {
        for (long old : this.framebuffers.values()) {
            VulkanGL.ENCODER.queueForDestroy(() -> vkDestroyFramebuffer(VulkanGL.VK, old, null));
        }
        this.framebuffers.clear();
    }
}
