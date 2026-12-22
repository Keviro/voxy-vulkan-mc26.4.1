package me.cortex.voxy.client.core.rendering.util;

import me.cortex.voxy.client.core.util.GlDeviceUtil;
import net.minecraft.client.Minecraft;

import static me.cortex.voxy.client.core.gl.VoxyGL.*;

public class LightMapHelper {
    private static final int LM_SAMPLER;
    static {
        LM_SAMPLER = glCreateSamplers();
        glSamplerParameteri(LM_SAMPLER, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glSamplerParameteri(LM_SAMPLER, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glSamplerParameteri(LM_SAMPLER, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glSamplerParameteri(LM_SAMPLER, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glSamplerParameteri(LM_SAMPLER, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
    }

    public static void bind(int lightingIndex) {
        glBindSampler(lightingIndex, LM_SAMPLER);
        glBindTextureUnit(lightingIndex, getLightmapTextureId());
    }

    public static int getLightmapTextureId() {
        return GlDeviceUtil.glId(Minecraft.getInstance().gameRenderer.levelLightmap());
    }
}