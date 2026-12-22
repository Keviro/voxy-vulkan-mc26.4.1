package me.cortex.voxy.client.iris;

import me.cortex.voxy.client.core.IrisVoxyRenderPipeline;
import me.cortex.voxy.client.core.gl.GlTexture;
import me.cortex.voxy.client.core.rendering.util.DepthFramebuffer;
import me.cortex.voxy.client.core.util.GlDeviceUtil;
import net.irisshaders.iris.backend.IrisImage;
import net.irisshaders.iris.gl.sampler.GlSampler;
import net.irisshaders.iris.gl.sampler.SamplerHolder;
import net.irisshaders.iris.gl.texture.TextureType;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;

import java.nio.ByteBuffer;
import java.util.function.Function;

public class VoxySamplers {
    public static void addSamplers(IrisRenderingPipeline pipeline, SamplerHolder samplers) {
        var patchData = ((IGetVoxyPatchData)pipeline).voxy$getPatchData();
        if (patchData != null) {
            String[] opaqueNames = new String[]{"vxDepthTexOpaque"};
            String[] translucentNames = new String[]{"vxDepthTexTrans"};
            /*
            if (IrisShaderPatch.IMPERSONATE_DISTANT_HORIZONS) {
                opaqueNames = new String[]{"vxDepthTexOpaque", "dhDepthTex1"};
                translucentNames = new String[]{"vxDepthTexTrans", "dhDepthTex", "dhDepthTex0"};
            }*/

            addDepthSampler(pipeline, samplers, pipe->pipe.fb, opaqueNames);
            addDepthSampler(pipeline, samplers, pipe->pipe.fbTranslucent, translucentNames);
        }
    }

    private static void addDepthSampler(IrisRenderingPipeline pipeline, SamplerHolder samplers, Function<IrisVoxyRenderPipeline, DepthFramebuffer> framebuffer, String... names) {
        var image = new DepthImage(pipeline, framebuffer);
        samplers.addTextureSampler(new SamplerHolder.TextureBinding(names[0], null, ()->GlSampler.MIPPED_NEAREST_NEAREST, null, ()->image), false, names);
    }

    private record DepthImage(IrisRenderingPipeline pipeline, Function<IrisVoxyRenderPipeline, DepthFramebuffer> framebuffer) implements IrisImage {
        private GlTexture texture() {
            var pipeData = ((IGetIrisVoxyPipelineData)this.pipeline).voxy$getPipelineData();
            if (pipeData == null || pipeData.thePipeline == null) {
                return null;
            }
            //In theory the first frame could be null
            return this.framebuffer.apply(pipeData.thePipeline).getDepthTex();
        }

        @Override
        public TextureType getType() {
            return TextureType.TEXTURE_2D;
        }

        @Override
        public long getView() {
            var texture = this.texture();
            return GlDeviceUtil.view(texture == null ? 0 : texture.id);
        }

        @Override
        public int getWidth() {
            var texture = this.texture();
            return texture == null ? 0 : texture.getWidth();
        }

        @Override
        public int getHeight() {
            var texture = this.texture();
            return texture == null ? 0 : texture.getHeight();
        }

        @Override
        public int getDepth() {
            return 1;
        }

        @Override
        public void upload(ByteBuffer data) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {}
    }
}
