package me.cortex.voxy.client.core.vk;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import me.cortex.voxy.client.core.gl.shader.ShaderType;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.util.*;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK12.*;

final class VulkanProgram {
    private static final Pattern UNIFORM = Pattern.compile("layout\\s*\\(([^)]*)\\)\\s*uniform\\s+(?:\\w+\\s+)+?(\\w+)\\s*;");
    private static final Pattern UNIFORM_LOCATION = Pattern.compile("\\blocation\\s*=\\s*(\\d+)");
    private static final long COMPILER = shaderc_compiler_initialize();
    private static final Map<Source, int[]> COMPILED = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Source, int[]> eldest) {
            return this.size() > 64;
        }
    };

    private record Source(ShaderType type, String text) {}

    record Binding(SpirvModule.Kind kind, int slot, int viewType) {}

    record DefaultBlock(int binding, int offset, int size) {}

    record Stencil(int func, int fail, int depthFail, int pass, int compareMask, int writeMask) {}

    record Blend(boolean enabled, int srcColour, int dstColour, int srcAlpha, int dstAlpha, int mask) {}

    record PipelineKey(long renderPass, int topology, boolean cull, int frontFace, boolean depthTest, boolean depthWrite, int depthFunc, Stencil stencil, List<Blend> blend) {}

    final Binding[] bindings;
    final DefaultBlock[] defaultBlocks;
    final long setLayout;
    final long layout;
    final long computePipeline;
    final long uniformData;
    final int uniformSize;
    private final Int2ObjectOpenHashMap<IntArrayList> uniformOffsets = new Int2ObjectOpenHashMap<>();
    private final Map<PipelineKey, Long> pipelines = new HashMap<>();
    private final Map<ShaderType, Long> modules = new EnumMap<>(ShaderType.class);

    VulkanProgram(Map<ShaderType, String> sources) {
        var stages = new EnumMap<ShaderType, SpirvModule>(ShaderType.class);
        sources.forEach((type, source) -> stages.put(type, new SpirvModule(COMPILED.computeIfAbsent(new Source(type, source), VulkanProgram::compile).clone())));
        linkVaryings(stages.get(ShaderType.VERTEX), stages.get(ShaderType.FRAGMENT));

        var bindings = new LinkedHashMap<Binding, Integer>();
        var blocks = new ArrayList<DefaultBlock>();
        int uniformSize = 0;
        for (var stage : stages.entrySet()) {
            var module = stage.getValue();
            for (var resource : module.resources) {
                int binding;
                if (resource.name().equals("gl_DefaultUniformBlock")) {
                    binding = bindings.size();
                    bindings.put(new Binding(null, binding, 0), binding);
                    int size = this.addUniforms(module, resource.struct(), preprocess(stage.getKey(), sources.get(stage.getKey())), uniformSize);
                    blocks.add(new DefaultBlock(binding, uniformSize, size));
                    uniformSize += size;
                } else {
                    var key = new Binding(resource.kind(), module.get(resource.id(), SpirvModule.BINDING), resource.imageType());
                    binding = bindings.computeIfAbsent(key, k -> bindings.size());
                }
                module.set(resource.id(), SpirvModule.BINDING, binding);
                module.set(resource.id(), SpirvModule.DESCRIPTOR_SET, 0);
            }
        }
        this.bindings = bindings.keySet().toArray(Binding[]::new);
        this.defaultBlocks = blocks.toArray(DefaultBlock[]::new);
        this.uniformSize = uniformSize;
        this.uniformData = uniformSize == 0 ? 0 : MemoryUtil.nmemCalloc(1, uniformSize);

        try (var stack = MemoryStack.stackPush()) {
            var pointer = stack.mallocLong(1);
            var layoutBindings = VkDescriptorSetLayoutBinding.calloc(this.bindings.length, stack);
            for (int i = 0; i < this.bindings.length; i++) {
                layoutBindings.get(i).binding(i).descriptorCount(1).descriptorType(descriptorType(this.bindings[i].kind)).stageFlags(VK_SHADER_STAGE_ALL);
            }
            VulkanGL.check(vkCreateDescriptorSetLayout(VulkanGL.VK, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(layoutBindings), null, pointer));
            this.setLayout = pointer.get(0);
            VulkanGL.check(vkCreatePipelineLayout(VulkanGL.VK, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(this.setLayout)), null, pointer));
            this.layout = pointer.get(0);
            for (var stage : stages.entrySet()) {
                var code = MemoryUtil.memAlloc(stage.getValue().code.length * 4);
                code.asIntBuffer().put(stage.getValue().code);
                VulkanGL.check(vkCreateShaderModule(VulkanGL.VK, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code), null, pointer));
                MemoryUtil.memFree(code);
                this.modules.put(stage.getKey(), pointer.get(0));
            }
            if (this.modules.containsKey(ShaderType.COMPUTE)) {
                var info = VkComputePipelineCreateInfo.calloc(1, stack).sType$Default().layout(this.layout);
                info.stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(this.modules.get(ShaderType.COMPUTE)).pName(stack.UTF8("main"));
                VulkanGL.check(vkCreateComputePipelines(VulkanGL.VK, 0, info, null, pointer));
                this.computePipeline = pointer.get(0);
            } else {
                this.computePipeline = 0;
            }
        }
    }

    static int descriptorType(SpirvModule.Kind kind) {
        return switch (kind) {
            case null -> VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
            case UNIFORM_BUFFER -> VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
            case STORAGE_BUFFER -> VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            case TEXTURE -> VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            case IMAGE -> VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
        };
    }

    void writeUniform(int location, LongConsumer writer) {
        for (int offset : this.uniformOffsets.getOrDefault(location, IntArrayList.of())) {
            writer.accept(this.uniformData + offset);
        }
    }

    private int addUniforms(SpirvModule module, int struct, String source, int base) {
        var locations = new HashMap<String, Integer>();
        var matcher = UNIFORM.matcher(source);
        while (matcher.find()) {
            var location = UNIFORM_LOCATION.matcher(matcher.group(1));
            if (location.find()) {
                locations.put(matcher.group(2), Integer.parseInt(location.group(1)));
            }
        }
        int end = 0;
        for (int i = 0; i < module.memberCount(struct); i++) {
            var location = locations.get(module.memberName(struct, i));
            if (location == null) {
                throw new IllegalStateException("Uniform without location: " + module.memberName(struct, i));
            }
            this.uniformOffsets.computeIfAbsent((int) location, k -> new IntArrayList()).add(base + module.memberOffset(struct, i));
            end = Math.max(end, module.memberOffset(struct, i));
        }
        return (end + 64 + 255) & ~255;
    }

    private static void linkVaryings(SpirvModule vertex, SpirvModule fragment) {
        if (vertex == null || fragment == null) {
            return;
        }
        for (var input : fragment.inputs) {
            for (var output : vertex.outputs) {
                if (output.name().equals(input.name())) {
                    fragment.set(input.id(), SpirvModule.LOCATION, vertex.get(output.id(), SpirvModule.LOCATION));
                }
            }
        }
    }

    private static String patch(String source) {
        return source
                .replace("gl_DepthRange.near", "0.0")
                .replace("gl_DepthRange.far", "1.0")
                .replace("gl_DepthRange.diff", "1.0")
                .replace("gl_InstanceID", "(gl_InstanceIndex-gl_BaseInstance)")
                .replaceAll("#extension\\s+GL_ARB_gpu_shader_int64\\s*:\\s*enable", "")
                .replace("GL_ARB_gpu_shader_int64", "VOXY_NO_INT64");
    }

    private static int kind(ShaderType type) {
        return switch (type) {
            case VERTEX -> shaderc_vertex_shader;
            case FRAGMENT -> shaderc_fragment_shader;
            case COMPUTE -> shaderc_compute_shader;
            default -> throw new IllegalArgumentException("Unsupported shader type " + type);
        };
    }

    private static long options(String source) {
        long options = shaderc_compile_options_initialize();
        shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
        shaderc_compile_options_set_vulkan_rules_relaxed(options, true);
        shaderc_compile_options_set_auto_map_locations(options, true);
        shaderc_compile_options_set_auto_bind_uniforms(options, true);
        shaderc_compile_options_set_generate_debug_info(options);
        if (source.startsWith("#version 330")) {
            shaderc_compile_options_set_forced_version_profile(options, 460, shaderc_profile_core);
        }
        return options;
    }

    private static int[] compile(Source source) {
        long result = shaderc(source.type, source.text, false);
        try {
            var words = Objects.requireNonNull(shaderc_result_get_bytes(result)).asIntBuffer();
            var code = new int[words.remaining()];
            words.get(code);
            return code;
        } finally {
            shaderc_result_release(result);
        }
    }

    private static String preprocess(ShaderType type, String source) {
        long result = shaderc(type, source, true);
        try {
            return MemoryUtil.memUTF8(Objects.requireNonNull(shaderc_result_get_bytes(result)));
        } finally {
            shaderc_result_release(result);
        }
    }

    private static long shaderc(ShaderType type, String source, boolean preprocess) {
        source = patch(source);
        var text = MemoryUtil.memUTF8(source, false);
        var name = MemoryUtil.memUTF8(type.name());
        var entry = MemoryUtil.memUTF8("main");
        long options = options(source);
        long result = preprocess ? shaderc_compile_into_preprocessed_text(COMPILER, text, kind(type), name, entry, options) : shaderc_compile_into_spv(COMPILER, text, kind(type), name, entry, options);
        shaderc_compile_options_release(options);
        MemoryUtil.memFree(text);
        MemoryUtil.memFree(name);
        MemoryUtil.memFree(entry);
        if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
            var message = shaderc_result_get_error_message(result);
            shaderc_result_release(result);
            throw new RuntimeException("Shader compilation failed of type " + type.name() + ": " + message);
        }
        return result;
    }

    long pipeline(PipelineKey key) {
        return this.pipelines.computeIfAbsent(key, this::createPipeline);
    }

    private long createPipeline(PipelineKey key) {
        try (var stack = MemoryStack.stackPush()) {
            var stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(this.modules.get(ShaderType.VERTEX)).pName(stack.UTF8("main"));
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(this.modules.get(ShaderType.FRAGMENT)).pName(stack.UTF8("main"));
            var depth = VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default().depthTestEnable(key.depthTest).depthWriteEnable(key.depthWrite).depthCompareOp(key.depthFunc);
            if (key.stencil != null) {
                depth.stencilTestEnable(true).front().compareOp(key.stencil.func).failOp(key.stencil.fail).depthFailOp(key.stencil.depthFail).passOp(key.stencil.pass)
                        .compareMask(key.stencil.compareMask).writeMask(key.stencil.writeMask);
                depth.back(depth.front());
            }
            var raster = VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                    .polygonMode(VK_POLYGON_MODE_FILL)
                    .cullMode(key.cull ? VK_CULL_MODE_BACK_BIT : VK_CULL_MODE_NONE)
                    .frontFace(key.frontFace)
                    .lineWidth(1);
            var blend = VkPipelineColorBlendAttachmentState.calloc(key.blend.size(), stack);
            for (int i = 0; i < key.blend.size(); i++) {
                var target = key.blend.get(i);
                blend.get(i).blendEnable(target.enabled).srcColorBlendFactor(target.srcColour).dstColorBlendFactor(target.dstColour)
                        .srcAlphaBlendFactor(target.srcAlpha).dstAlphaBlendFactor(target.dstAlpha).colorWriteMask(target.mask);
            }
            var info = VkGraphicsPipelineCreateInfo.calloc(1, stack).sType$Default()
                    .pStages(stages).layout(this.layout).renderPass(key.renderPass)
                    .pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default())
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default().topology(key.topology))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default().viewportCount(1).scissorCount(1))
                    .pRasterizationState(raster)
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default().rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pDepthStencilState(depth)
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(blend))
                    .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default().pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_STENCIL_REFERENCE)));
            var pointer = stack.mallocLong(1);
            VulkanGL.check(vkCreateGraphicsPipelines(VulkanGL.VK, 0, info, null, pointer));
            return pointer.get(0);
        }
    }

    void destroy() {
        this.pipelines.values().forEach(pipeline -> vkDestroyPipeline(VulkanGL.VK, pipeline, null));
        vkDestroyPipeline(VulkanGL.VK, this.computePipeline, null);
        this.modules.values().forEach(module -> vkDestroyShaderModule(VulkanGL.VK, module, null));
        vkDestroyPipelineLayout(VulkanGL.VK, this.layout, null);
        vkDestroyDescriptorSetLayout(VulkanGL.VK, this.setLayout, null);
        MemoryUtil.nmemFree(this.uniformData);
    }
}
