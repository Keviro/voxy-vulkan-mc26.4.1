package me.cortex.voxy.client.core.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import me.cortex.voxy.client.core.vk.VulkanGL;
import org.lwjgl.opengl.ARBDrawBuffersBlend;
import org.lwjgl.opengl.ARBIndirectParameters;
import org.lwjgl.opengl.GL46C;

public class VoxyGL extends GL46C {
    public static final boolean VULKAN = RenderSystem.getDevice() instanceof FrontendGpuDevice device && device.backend instanceof VulkanDevice;

    public static int glCreateBuffers() {
        return VULKAN ? VulkanGL.glCreateBuffers() : GL46C.glCreateBuffers();
    }

    public static void nglNamedBufferStorage(int buffer, long size, long data, int flags) {
        if (VULKAN) VulkanGL.glNamedBufferStorage(buffer, size, data, flags);
        else GL46C.nglNamedBufferStorage(buffer, size, data, flags);
    }

    public static void glNamedBufferStorage(int buffer, long size, int flags) {
        if (VULKAN) VulkanGL.glNamedBufferStorage(buffer, size, flags);
        else GL46C.glNamedBufferStorage(buffer, size, flags);
    }

    public static long nglMapNamedBufferRange(int buffer, long offset, long length, int access) {
        return VULKAN ? VulkanGL.glMapNamedBufferRange(buffer, offset, length, access) : GL46C.nglMapNamedBufferRange(buffer, offset, length, access);
    }

    public static void glFlushMappedNamedBufferRange(int buffer, long offset, long length) {
        if (!VULKAN) GL46C.glFlushMappedNamedBufferRange(buffer, offset, length);
    }

    public static boolean glUnmapNamedBuffer(int buffer) {
        return VULKAN ? true : GL46C.glUnmapNamedBuffer(buffer);
    }

    public static void glDeleteBuffers(int buffer) {
        if (VULKAN) VulkanGL.glDeleteBuffers(buffer);
        else GL46C.glDeleteBuffers(buffer);
    }

    public static void nglClearNamedBufferData(int buffer, int internalFormat, int format, int type, long data) {
        if (VULKAN) VulkanGL.glClearNamedBufferData(buffer, internalFormat, format, type, data);
        else GL46C.nglClearNamedBufferData(buffer, internalFormat, format, type, data);
    }

    public static void nglClearNamedBufferSubData(int buffer, int internalFormat, long offset, long size, int format, int type, long data) {
        if (VULKAN) VulkanGL.glClearNamedBufferSubData(buffer, internalFormat, offset, size, format, type, data);
        else GL46C.nglClearNamedBufferSubData(buffer, internalFormat, offset, size, format, type, data);
    }

    public static void glCopyNamedBufferSubData(int readBuffer, int writeBuffer, long readOffset, long writeOffset, long size) {
        if (VULKAN) VulkanGL.glCopyNamedBufferSubData(readBuffer, writeBuffer, readOffset, writeOffset, size);
        else GL46C.glCopyNamedBufferSubData(readBuffer, writeBuffer, readOffset, writeOffset, size);
    }

    public static void glBindBuffer(int target, int buffer) {
        if (VULKAN) VulkanGL.glBindBuffer(target, buffer);
        else GL46C.glBindBuffer(target, buffer);
    }

    public static void glBindBufferBase(int target, int index, int buffer) {
        if (VULKAN) VulkanGL.glBindBufferBase(target, index, buffer);
        else GL46C.glBindBufferBase(target, index, buffer);
    }

    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) {
        if (VULKAN) VulkanGL.glBindBufferRange(target, index, buffer, offset, size);
        else GL46C.glBindBufferRange(target, index, buffer, offset, size);
    }

    public static int glCreateTextures(int target) {
        return VULKAN ? VulkanGL.glCreateTextures(target) : GL46C.glCreateTextures(target);
    }

    public static void glTextureStorage2D(int texture, int levels, int internalFormat, int width, int height) {
        if (VULKAN) VulkanGL.glTextureStorage2D(texture, levels, internalFormat, width, height);
        else GL46C.glTextureStorage2D(texture, levels, internalFormat, width, height);
    }

    public static void nglTextureSubImage2D(int texture, int level, int x, int y, int width, int height, int format, int type, long pixels) {
        if (VULKAN) VulkanGL.glTextureSubImage2D(texture, level, x, y, width, height, format, type, pixels);
        else GL46C.nglTextureSubImage2D(texture, level, x, y, width, height, format, type, pixels);
    }

    public static void nglClearTexImage(int texture, int level, int format, int type, long data) {
        if (VULKAN) VulkanGL.glClearTexImage(texture, level, format, type, data);
        else GL46C.nglClearTexImage(texture, level, format, type, data);
    }

    public static void glTextureParameteri(int texture, int name, int value) {
        if (VULKAN) VulkanGL.glTextureParameteri(texture, name, value);
        else GL46C.glTextureParameteri(texture, name, value);
    }

    public static void glTextureParameterf(int texture, int name, float value) {
        if (VULKAN) VulkanGL.glTextureParameterf(texture, name, value);
        else GL46C.glTextureParameterf(texture, name, value);
    }

    public static int glGetTextureLevelParameteri(int texture, int level, int name) {
        return VULKAN ? VulkanGL.glGetTextureLevelParameteri(texture, level, name) : GL46C.glGetTextureLevelParameteri(texture, level, name);
    }

    public static void glDeleteTextures(int texture) {
        if (VULKAN) VulkanGL.glDeleteTextures(texture);
        else GL46C.glDeleteTextures(texture);
    }

    public static void glBindTextureUnit(int unit, int texture) {
        if (VULKAN) VulkanGL.glBindTextureUnit(unit, texture);
        else GL46C.glBindTextureUnit(unit, texture);
    }

    public static void glBindImageTexture(int unit, int texture, int level, boolean layered, int layer, int access, int format) {
        if (VULKAN) VulkanGL.glBindImageTexture(unit, texture, level, layered, layer, access, format);
        else GL46C.glBindImageTexture(unit, texture, level, layered, layer, access, format);
    }

    public static int glGenSamplers() {
        return VULKAN ? VulkanGL.glGenSamplers() : GL46C.glGenSamplers();
    }

    public static int glCreateSamplers() {
        return VULKAN ? VulkanGL.glGenSamplers() : GL46C.glCreateSamplers();
    }

    public static void glSamplerParameteri(int sampler, int name, int value) {
        if (VULKAN) VulkanGL.glSamplerParameteri(sampler, name, value);
        else GL46C.glSamplerParameteri(sampler, name, value);
    }

    public static void glDeleteSamplers(int sampler) {
        if (VULKAN) VulkanGL.glDeleteSamplers(sampler);
        else GL46C.glDeleteSamplers(sampler);
    }

    public static void glBindSampler(int unit, int sampler) {
        if (VULKAN) VulkanGL.glBindSampler(unit, sampler);
        else GL46C.glBindSampler(unit, sampler);
    }

    public static int glCreateFramebuffers() {
        return VULKAN ? VulkanGL.glCreateFramebuffers() : GL46C.glCreateFramebuffers();
    }

    public static void glNamedFramebufferTexture(int framebuffer, int attachment, int texture, int level) {
        if (VULKAN) VulkanGL.glNamedFramebufferTexture(framebuffer, attachment, texture, level);
        else GL46C.glNamedFramebufferTexture(framebuffer, attachment, texture, level);
    }

    public static void glNamedFramebufferDrawBuffer(int framebuffer, int buffer) {
        if (VULKAN) VulkanGL.glNamedFramebufferDrawBuffer(framebuffer, buffer);
        else GL46C.glNamedFramebufferDrawBuffer(framebuffer, buffer);
    }

    public static void glNamedFramebufferDrawBuffers(int framebuffer, int[] buffers) {
        if (VULKAN) VulkanGL.glNamedFramebufferDrawBuffers(framebuffer, buffers);
        else GL46C.glNamedFramebufferDrawBuffers(framebuffer, buffers);
    }

    public static int glCheckNamedFramebufferStatus(int framebuffer, int target) {
        return VULKAN ? GL_FRAMEBUFFER_COMPLETE : GL46C.glCheckNamedFramebufferStatus(framebuffer, target);
    }

    public static void glClearNamedFramebufferfi(int framebuffer, int buffer, int drawBuffer, float depth, int stencil) {
        if (VULKAN) VulkanGL.glClearNamedFramebufferfi(framebuffer, buffer, drawBuffer, depth, stencil);
        else GL46C.glClearNamedFramebufferfi(framebuffer, buffer, drawBuffer, depth, stencil);
    }

    public static void nglClearNamedFramebufferfv(int framebuffer, int buffer, int drawBuffer, long value) {
        if (VULKAN) VulkanGL.glClearNamedFramebufferfv(framebuffer, buffer, drawBuffer, value);
        else GL46C.nglClearNamedFramebufferfv(framebuffer, buffer, drawBuffer, value);
    }

    public static void nglClearNamedFramebufferiv(int framebuffer, int buffer, int drawBuffer, long value) {
        if (VULKAN) VulkanGL.glClearNamedFramebufferiv(framebuffer, buffer, drawBuffer, value);
        else GL46C.nglClearNamedFramebufferiv(framebuffer, buffer, drawBuffer, value);
    }

    public static void glDeleteFramebuffers(int framebuffer) {
        if (VULKAN) VulkanGL.glDeleteFramebuffers(framebuffer);
        else GL46C.glDeleteFramebuffers(framebuffer);
    }

    public static void glBindFramebuffer(int target, int framebuffer) {
        if (VULKAN) VulkanGL.glBindFramebuffer(target, framebuffer);
        else GL46C.glBindFramebuffer(target, framebuffer);
    }

    public static void glClearColor(float red, float green, float blue, float alpha) {
        if (VULKAN) VulkanGL.glClearColor(red, green, blue, alpha);
        else GL46C.glClearColor(red, green, blue, alpha);
    }

    public static void glClear(int mask) {
        if (VULKAN) VulkanGL.glClear(mask);
        else GL46C.glClear(mask);
    }

    public static void glUseProgram(int program) {
        if (VULKAN) VulkanGL.glUseProgram(program);
        else GL46C.glUseProgram(program);
    }

    public static void glDeleteProgram(int program) {
        if (VULKAN) VulkanGL.glDeleteProgram(program);
        else GL46C.glDeleteProgram(program);
    }

    public static void glUniform1i(int location, int x) {
        if (VULKAN) VulkanGL.glUniform1i(location, x);
        else GL46C.glUniform1i(location, x);
    }

    public static void glUniform1ui(int location, int x) {
        if (VULKAN) VulkanGL.glUniform1ui(location, x);
        else GL46C.glUniform1ui(location, x);
    }

    public static void glUniform2f(int location, float x, float y) {
        if (VULKAN) VulkanGL.glUniform2f(location, x, y);
        else GL46C.glUniform2f(location, x, y);
    }

    public static void glUniform4f(int location, float x, float y, float z, float w) {
        if (VULKAN) VulkanGL.glUniform4f(location, x, y, z, w);
        else GL46C.glUniform4f(location, x, y, z, w);
    }

    public static void nglUniformMatrix4fv(int location, int count, boolean transpose, long value) {
        if (VULKAN) VulkanGL.glUniformMatrix4fv(location, count, transpose, value);
        else GL46C.nglUniformMatrix4fv(location, count, transpose, value);
    }

    public static int glGenVertexArrays() {
        return VULKAN ? 0 : GL46C.glGenVertexArrays();
    }

    public static int glCreateVertexArrays() {
        return VULKAN ? 0 : GL46C.glCreateVertexArrays();
    }

    public static void glBindVertexArray(int array) {
        if (!VULKAN) GL46C.glBindVertexArray(array);
    }

    public static void glEnable(int target) {
        if (VULKAN) VulkanGL.glEnable(target);
        else GL46C.glEnable(target);
    }

    public static void glDisable(int target) {
        if (VULKAN) VulkanGL.glDisable(target);
        else GL46C.glDisable(target);
    }

    public static void glEnablei(int target, int index) {
        if (VULKAN) VulkanGL.glEnablei(target, index);
        else GL46C.glEnablei(target, index);
    }

    public static void glDisablei(int target, int index) {
        if (VULKAN) VulkanGL.glDisablei(target, index);
        else GL46C.glDisablei(target, index);
    }

    public static void glDepthFunc(int func) {
        if (VULKAN) VulkanGL.glDepthFunc(func);
        else GL46C.glDepthFunc(func);
    }

    public static void glDepthMask(boolean flag) {
        if (VULKAN) VulkanGL.glDepthMask(flag);
        else GL46C.glDepthMask(flag);
    }

    public static void glStencilFunc(int func, int ref, int mask) {
        if (VULKAN) VulkanGL.glStencilFunc(func, ref, mask);
        else GL46C.glStencilFunc(func, ref, mask);
    }

    public static void glStencilOp(int fail, int depthFail, int depthPass) {
        if (VULKAN) VulkanGL.glStencilOp(fail, depthFail, depthPass);
        else GL46C.glStencilOp(fail, depthFail, depthPass);
    }

    public static void glStencilMask(int mask) {
        if (VULKAN) VulkanGL.glStencilMask(mask);
        else GL46C.glStencilMask(mask);
    }

    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        if (VULKAN) VulkanGL.glColorMask(red, green, blue, alpha);
        else GL46C.glColorMask(red, green, blue, alpha);
    }

    public static void glBlendFuncSeparate(int srcColour, int dstColour, int srcAlpha, int dstAlpha) {
        if (VULKAN) VulkanGL.glBlendFuncSeparate(srcColour, dstColour, srcAlpha, dstAlpha);
        else GL46C.glBlendFuncSeparate(srcColour, dstColour, srcAlpha, dstAlpha);
    }

    public static void glFrontFace(int dir) {
        if (VULKAN) VulkanGL.glFrontFace(dir);
        else GL46C.glFrontFace(dir);
    }

    public static void glPolygonMode(int face, int mode) {
        if (!VULKAN) GL46C.glPolygonMode(face, mode);
    }

    public static void glProvokingVertex(int mode) {
        if (!VULKAN) GL46C.glProvokingVertex(mode);
    }

    public static void glPixelStorei(int name, int value) {
        if (!VULKAN) GL46C.glPixelStorei(name, value);
    }

    public static void glViewport(int x, int y, int width, int height) {
        if (VULKAN) VulkanGL.glViewport(x, y, width, height);
        else GL46C.glViewport(x, y, width, height);
    }

    public static void glDrawArrays(int mode, int first, int count) {
        if (VULKAN) VulkanGL.glDrawArrays(mode, first, count);
        else GL46C.glDrawArrays(mode, first, count);
    }

    public static void glDrawElements(int mode, int count, int type, long indices) {
        if (VULKAN) VulkanGL.glDrawElementsInstancedBaseInstance(mode, count, type, indices, 1, 0);
        else GL46C.glDrawElements(mode, count, type, indices);
    }

    public static void glDrawElementsInstanced(int mode, int count, int type, long indices, int instances) {
        if (VULKAN) VulkanGL.glDrawElementsInstancedBaseInstance(mode, count, type, indices, instances, 0);
        else GL46C.glDrawElementsInstanced(mode, count, type, indices, instances);
    }

    public static void glDrawElementsInstancedBaseInstance(int mode, int count, int type, long indices, int instances, int baseInstance) {
        if (VULKAN) VulkanGL.glDrawElementsInstancedBaseInstance(mode, count, type, indices, instances, baseInstance);
        else GL46C.glDrawElementsInstancedBaseInstance(mode, count, type, indices, instances, baseInstance);
    }

    public static void glDrawElementsIndirect(int mode, int type, long indirect) {
        if (VULKAN) VulkanGL.glDrawElementsIndirect(mode, type, indirect);
        else GL46C.glDrawElementsIndirect(mode, type, indirect);
    }

    public static void glDispatchCompute(int x, int y, int z) {
        if (VULKAN) VulkanGL.glDispatchCompute(x, y, z);
        else GL46C.glDispatchCompute(x, y, z);
    }

    public static void glDispatchComputeIndirect(long indirect) {
        if (VULKAN) VulkanGL.glDispatchComputeIndirect(indirect);
        else GL46C.glDispatchComputeIndirect(indirect);
    }

    public static void glMemoryBarrier(int barriers) {
        if (VULKAN) VulkanGL.glMemoryBarrier(barriers);
        else GL46C.glMemoryBarrier(barriers);
    }

    public static void glTextureBarrier() {
        if (VULKAN) VulkanGL.glTextureBarrier();
        else GL46C.glTextureBarrier();
    }

    public static long glFenceSync(int condition, int flags) {
        return VULKAN ? VulkanGL.glFenceSync(condition, flags) : GL46C.glFenceSync(condition, flags);
    }

    public static void nglGetSynciv(long sync, int name, int count, long length, long values) {
        if (VULKAN) VulkanGL.glGetSynciv(sync, name, count, length, values);
        else GL46C.nglGetSynciv(sync, name, count, length, values);
    }

    public static void glDeleteSync(long sync) {
        if (VULKAN) VulkanGL.glDeleteSync(sync);
        else GL46C.glDeleteSync(sync);
    }

    public static void glFinish() {
        if (VULKAN) VulkanGL.glFinish();
        else GL46C.glFinish();
    }

    public static int glGenQueries() {
        return VULKAN ? VulkanGL.glGenQueries() : GL46C.glGenQueries();
    }

    public static void glQueryCounter(int query, int target) {
        if (VULKAN) VulkanGL.glQueryCounter(query, target);
        else GL46C.glQueryCounter(query, target);
    }

    public static int glGetQueryObjecti(int query, int name) {
        return VULKAN ? VulkanGL.glGetQueryObjecti(query, name) : GL46C.glGetQueryObjecti(query, name);
    }

    public static long glGetQueryObjecti64(int query, int name) {
        return VULKAN ? VulkanGL.glGetQueryObjecti64(query, name) : GL46C.glGetQueryObjecti64(query, name);
    }

    public static void glDeleteQueries(int query) {
        if (VULKAN) VulkanGL.glDeleteQueries(query);
        else GL46C.glDeleteQueries(query);
    }

    public static int glGetInteger(int name) {
        return VULKAN ? VulkanGL.glGetInteger(name) : GL46C.glGetInteger(name);
    }

    public static void glGetIntegerv(int name, int[] values) {
        if (VULKAN) VulkanGL.glGetIntegerv(name, values);
        else GL46C.glGetIntegerv(name, values);
    }

    public static int glGetIntegeri(int target, int index) {
        return VULKAN ? VulkanGL.glGetIntegeri(target, index) : GL46C.glGetIntegeri(target, index);
    }

    public static int glGetError() {
        return VULKAN ? GL_NO_ERROR : GL46C.glGetError();
    }

    public static void glMultiDrawElementsIndirectCountARB(int mode, int type, long indirect, long drawCount, int maxDrawCount, int stride) {
        if (VULKAN) VulkanGL.glMultiDrawElementsIndirectCountARB(mode, type, indirect, drawCount, maxDrawCount, stride);
        else ARBIndirectParameters.glMultiDrawElementsIndirectCountARB(mode, type, indirect, drawCount, maxDrawCount, stride);
    }

    public static void glBlendFuncSeparateiARB(int buffer, int srcColour, int dstColour, int srcAlpha, int dstAlpha) {
        if (VULKAN) VulkanGL.glBlendFuncSeparateiARB(buffer, srcColour, dstColour, srcAlpha, dstAlpha);
        else ARBDrawBuffersBlend.glBlendFuncSeparateiARB(buffer, srcColour, dstColour, srcAlpha, dstAlpha);
    }

    public static void glDeleteQueries(int[] queries) {
        for (int query : queries) glDeleteQueries(query);
    }

    public static void glDeleteVertexArrays(int array) {
        if (!VULKAN) GL46C.glDeleteVertexArrays(array);
    }

    public static void glObjectLabel(int identifier, int name, CharSequence label) {
        if (!VULKAN) GL46C.glObjectLabel(identifier, name, label);
    }

    public static void glBlitNamedFramebuffer(int readFramebuffer, int drawFramebuffer, int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        if (VULKAN) VulkanGL.glBlitNamedFramebuffer(readFramebuffer, drawFramebuffer, srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
        else GL46C.glBlitNamedFramebuffer(readFramebuffer, drawFramebuffer, srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }
}
