package me.cortex.voxy.client.core.vk;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkSamplerCreateInfo;

import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL46C.*;
import static org.lwjgl.vulkan.VK12.*;

final class VulkanSampler {
    private record Key(int minFilter, int magFilter, int wrapS, int wrapT, int wrapR, int compareMode, int compareFunc, float minLod, float maxLod, boolean filterable) {}

    static final Map<Key, Long> CACHE = new HashMap<>();

    private final long external;
    private int minFilter = GL_NEAREST_MIPMAP_LINEAR;
    private int magFilter = GL_LINEAR;
    private int wrapS = GL_REPEAT;
    private int wrapT = GL_REPEAT;
    private int wrapR = GL_REPEAT;
    private int compareMode = GL_NONE;
    private int compareFunc = GL_LEQUAL;
    private float minLod = -1000;
    private float maxLod = 1000;

    VulkanSampler() {
        this(0);
    }

    VulkanSampler(long external) {
        this.external = external;
    }

    void set(int name, float value) {
        switch (name) {
            case GL_TEXTURE_MIN_FILTER -> this.minFilter = (int) value;
            case GL_TEXTURE_MAG_FILTER -> this.magFilter = (int) value;
            case GL_TEXTURE_WRAP_S -> this.wrapS = (int) value;
            case GL_TEXTURE_WRAP_T -> this.wrapT = (int) value;
            case GL_TEXTURE_WRAP_R -> this.wrapR = (int) value;
            case GL_TEXTURE_COMPARE_MODE -> this.compareMode = (int) value;
            case GL_TEXTURE_COMPARE_FUNC -> this.compareFunc = (int) value;
            case GL_TEXTURE_MIN_LOD -> this.minLod = value;
            case GL_TEXTURE_MAX_LOD -> this.maxLod = value;
            default -> throw new IllegalArgumentException("Unsupported sampler parameter " + name);
        }
    }

    long handle(boolean filterable) {
        if (this.external != 0) {
            return this.external;
        }
        return CACHE.computeIfAbsent(new Key(this.minFilter, this.magFilter, this.wrapS, this.wrapT, this.wrapR, this.compareMode, this.compareFunc, this.minLod, this.maxLod, filterable), VulkanSampler::create);
    }

    private static long create(Key key) {
        boolean mipmapped = key.minFilter != GL_NEAREST && key.minFilter != GL_LINEAR;
        boolean linearMin = key.minFilter == GL_LINEAR || key.minFilter == GL_LINEAR_MIPMAP_NEAREST || key.minFilter == GL_LINEAR_MIPMAP_LINEAR;
        boolean linearMip = key.minFilter == GL_NEAREST_MIPMAP_LINEAR || key.minFilter == GL_LINEAR_MIPMAP_LINEAR;
        try (var stack = MemoryStack.stackPush()) {
            var pointer = stack.mallocLong(1);
            VulkanGL.check(vkCreateSampler(VulkanGL.VK, VkSamplerCreateInfo.calloc(stack).sType$Default()
                    .minFilter(linearMin && key.filterable ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .magFilter(key.magFilter == GL_LINEAR && key.filterable ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .mipmapMode(linearMip && key.filterable ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(wrap(key.wrapS)).addressModeV(wrap(key.wrapT)).addressModeW(wrap(key.wrapR))
                    .compareEnable(key.compareMode != GL_NONE).compareOp(key.compareFunc - GL_NEVER)
                    .minLod(mipmapped ? key.minLod : 0).maxLod(mipmapped ? key.maxLod : 0.25f), null, pointer));
            return pointer.get(0);
        }
    }

    private static int wrap(int mode) {
        return switch (mode) {
            case GL_REPEAT -> VK_SAMPLER_ADDRESS_MODE_REPEAT;
            case GL_CLAMP_TO_EDGE -> VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            default -> throw new IllegalArgumentException("Unsupported wrap mode " + mode);
        };
    }
}
