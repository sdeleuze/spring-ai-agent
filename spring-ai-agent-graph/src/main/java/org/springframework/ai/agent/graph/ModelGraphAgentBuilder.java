/*
 * Copyright 2023-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.ai.agent.graph;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.model.ModelAccessor;
import org.springframework.ai.agent.tools.ToolsContext;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.util.Assert;

/**
 * Builder for {@link ModelGraphAgent}, obtained with
 * {@link ModelGraphAgent#builder(Graph, org.springframework.ai.chat.model.ChatModel)} or
 * {@link ModelGraphAgent#builder(Graph, ModelAccessor)}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public class ModelGraphAgentBuilder<I, O> extends AbstractAgentBuilder<ModelGraphAgentBuilder<I, O>> {

	private final Graph<I, O> graph;

	private final ModelAccessor modelAccessor;

	private @Nullable String instructions;

	private final List<ToolCallback> toolCallbacks = new ArrayList<>();

	ModelGraphAgentBuilder(Graph<I, O> graph, ModelAccessor modelAccessor) {
		this.graph = graph;
		this.modelAccessor = modelAccessor;
	}

	/**
	 * Variant of {@link #toolCallbacks(List)} with varargs.
	 */
	public ModelGraphAgentBuilder<I, O> toolCallbacks(ToolCallback... toolCallbacks) {
		return toolCallbacks(List.of(toolCallbacks));
	}

	/**
	 * Add tools the model can request, executed by the graph.
	 */
	public ModelGraphAgentBuilder<I, O> toolCallbacks(List<ToolCallback> toolCallbacks) {
		this.toolCallbacks.addAll(toolCallbacks);
		return this;
	}

	/**
	 * Add the {@link org.springframework.ai.tool.annotation.Tool @Tool} annotated methods
	 * of the given objects as tools.
	 */
	public ModelGraphAgentBuilder<I, O> tools(Object... toolObjects) {
		return toolCallbacks(ToolCallbacks.from(toolObjects));
	}

	/**
	 * Set the instructions of this agent, sent as a system message before the
	 * conversation with each model call of the agent, but not stored in the conversation.
	 */
	public ModelGraphAgentBuilder<I, O> instructions(String instructions) {
		Assert.hasText(instructions, "instructions must not be empty");
		this.instructions = instructions;
		return this;
	}

	/**
	 * Build a model-aware agent, with the tools of the model default options, if any,
	 * followed by the tools of this builder, see
	 * {@link ToolsContext#ToolsContext(ModelAccessor, List)}.
	 * @throws IllegalStateException if the graph contains nodes that need another context
	 * than a {@link ModelExecutionContext}, or if several tools have the same name
	 */
	public ModelGraphAgent<I, O> build() {
		GraphAgent.checkContextType(this.graph, ModelExecutionContext.class, "");
		return new ModelGraphAgent<>(this.graph, this, this.modelAccessor,
				new ToolsContext(this.modelAccessor, this.toolCallbacks), this.instructions);
	}

}
