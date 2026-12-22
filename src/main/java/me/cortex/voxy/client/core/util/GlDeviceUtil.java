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

public class GlDeviceUtil {
    public static GlStateManager stateManager() {
        if (RenderSystem.getDevice() instanceof FrontendGpuDevice device && device.backend instanceof GlDevice glDevice) {
            return glDevice.stateManager();
        }
        throw new IllegalStateException("Not running on the opengl backend");
    }

    public static int glId(GpuTextureView view) {
        return ((GlTextureView) view).glId();
    }

    public static int glId(GpuSampler sampler) {
        return ((GlSampler) sampler).getId();
    }

    public static int glId(GpuBuffer buffer) {
        return ((GlBuffer) buffer).handle();
    }
}
