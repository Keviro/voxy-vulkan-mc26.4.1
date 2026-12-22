package me.cortex.voxy.client.core.util;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlSampler;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import me.cortex.voxy.client.core.vk.VulkanGL;

import static me.cortex.voxy.client.core.gl.VoxyGL.VULKAN;

public class GlDeviceUtil {
    public static GlStateManager stateManager() {
        if (RenderSystem.getDevice() instanceof FrontendGpuDevice device && device.backend instanceof GlDevice glDevice) {
            return glDevice.stateManager();
        }
        throw new IllegalStateException("Not running on the opengl backend");
    }

    public static int glId(GpuTextureView view) {
        return VULKAN ? VulkanGL.texture(view) : ((GlTextureView) view).glId();
    }

    public static int glId(long view, int viewType) {
        return VULKAN ? VulkanGL.texture(view, viewType) : (int) view;
    }

    public static long view(int id) {
        return VULKAN ? VulkanGL.view(id) : id;
    }

    public static int glId(GpuSampler sampler) {
        return VULKAN ? VulkanGL.sampler(sampler) : ((GlSampler) sampler).getId();
    }

    public static int glId(GpuBuffer buffer) {
        return VULKAN ? VulkanGL.buffer(buffer) : ((GlBuffer) buffer).handle();
    }
}
