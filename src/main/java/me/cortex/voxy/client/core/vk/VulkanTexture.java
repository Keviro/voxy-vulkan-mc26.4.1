package me.cortex.voxy.client.core.vk;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkImageSubresourceRange;
import org.lwjgl.vulkan.VkImageViewCreateInfo;

import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.vulkan.VK12.*;

final class VulkanTexture {
    private record ViewKey(int base, int count, boolean attachment) {}

    final VulkanSampler parameters = new VulkanSampler();
    int baseLevel;
    int maxLevel = 1000;
    int format;
    int width;
    int height;
    int levels;
    int viewType;
    boolean filterable;
    long image;
    long allocation;
    private long externalView;
    private final Map<ViewKey, Long> views = new HashMap<>();

    VulkanTexture() {}

    VulkanTexture(long view, int viewType, int format, int width, int height) {
        this.externalView = view;
        this.viewType = viewType;
        this.format = format;
        this.width = width;
        this.height = height;
        this.levels = 1;
        this.filterable = VulkanGL.isFilterable(format);
    }

    long sampledView() {
        int base = Math.min(this.baseLevel, this.levels - 1);
        return this.view(base, Math.min(this.maxLevel, this.levels - 1) - base + 1, false);
    }

    long attachmentView(int level) {
        return this.view(level, 1, true);
    }

    private long view(int base, int count, boolean attachment) {
        if (this.externalView != 0) {
            return this.externalView;
        }
        return this.views.computeIfAbsent(new ViewKey(base, count, attachment && hasStencil(this.format)), key -> {
            try (var stack = MemoryStack.stackPush()) {
                var pointer = stack.mallocLong(1);
                var info = VkImageViewCreateInfo.calloc(stack).sType$Default().image(this.image).viewType(this.viewType).format(this.format);
                range(info.subresourceRange(), key.attachment ? aspects(this.format) : aspects(this.format) & ~VK_IMAGE_ASPECT_STENCIL_BIT, base, count);
                VulkanGL.check(vkCreateImageView(VulkanGL.VK, info, null, pointer));
                return pointer.get(0);
            }
        });
    }

    static void range(VkImageSubresourceRange range, int aspects, int base, int count) {
        range.aspectMask(aspects).baseMipLevel(base).levelCount(count).layerCount(VK_REMAINING_ARRAY_LAYERS);
    }

    static boolean hasDepth(int format) {
        return format >= VK_FORMAT_D16_UNORM && format <= VK_FORMAT_D32_SFLOAT_S8_UINT && format != VK_FORMAT_S8_UINT;
    }

    static boolean hasStencil(int format) {
        return format >= VK_FORMAT_S8_UINT && format <= VK_FORMAT_D32_SFLOAT_S8_UINT;
    }

    static int aspects(int format) {
        int aspects = (hasDepth(format) ? VK_IMAGE_ASPECT_DEPTH_BIT : 0) | (hasStencil(format) ? VK_IMAGE_ASPECT_STENCIL_BIT : 0);
        return aspects == 0 ? VK_IMAGE_ASPECT_COLOR_BIT : aspects;
    }

    void destroy() {
        this.views.values().forEach(view -> vkDestroyImageView(VulkanGL.VK, view, null));
        if (this.externalView == 0) {
            VulkanGL.destroyImage(this.image, this.allocation);
        }
    }
}
