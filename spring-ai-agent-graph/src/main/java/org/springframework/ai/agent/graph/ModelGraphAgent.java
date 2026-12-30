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

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.model.ModelAccessor;
import org.springframework.ai.agent.model.SimpleModelAccessor;
import org.springframework.ai.agent.tools.ToolsContext;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.graph.Graph;

/**
 * Graph-based agent whose nodes call a model and execute tools through a
 * {@link ModelExecutionContext}.
 *
 * <p>
 * The {@link ModelGraphAgentBuilder builder} configures the model, tools, and
 * instructions independently of any parent agent.
 *
 * <p>
 * The graph controls the model and tool calls, for example through
 * {@link org.springframework.ai.agent.graph.builtins.ToolCallLoop}. Use
 * {@link org.springframework.ai.agent.chatclient.ChatClientAgent} for an agent whose tool
 * loop is managed by a chat client.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @param <I> the agent input type
 * @param <O> the agent output type
 */
public class ModelGraphAgent<I, O> extends GraphAgent<I, O> {

	private final ModelAccessor modelAccessor;

	private final ToolsContext toolsContext;

	private final @Nullable String instructions;

	ModelGraphAgent(Graph<I, O> graph, AbstractAgentBuilder<?> builder, ModelAccessor modelAccessor,
			ToolsContext toolsContext, @Nullable String instructions) {
		super(graph, builder);
		this.modelAccessor = modelAccessor;
		this.toolsContext = toolsContext;
		this.instructions = instructions;
	}

	/**
	 * Create a builder for an agent running the given graph with the given model, with
	 * its default options.
	 */
	public static <I, O> ModelGraphAgentBuilder<I, O> builder(Graph<I, O> graph, ChatModel chatModel) {
		return builder(graph, new SimpleModelAccessor(chatModel));
	}

	/**
	 * Create a builder for an agent running the given graph with the given model
	 * accessor, a lower-level alternative to {@link #builder(Graph, ChatModel)}, to call
	 * the model through a {@link org.springframework.ai.chat.client.ChatClient} or to
	 * switch models per call.
	 */
	public static <I, O> ModelGraphAgentBuilder<I, O> builder(Graph<I, O> graph, ModelAccessor modelAccessor) {
		return new ModelGraphAgentBuilder<>(graph, modelAccessor);
	}

	/**
	 * Create a {@link ModelExecutionContext} with the model, tools and instructions of
	 * this agent.
	 */
	@Override
	protected ExecutionContext createRootContext(RunIdentification runId, ExecutionPipeline pipeline,
			boolean modelStreaming) {
		return ModelExecutionContext.root(runId, pipeline, modelStreaming, this.modelAccessor, this.toolsContext,
				this.instructions);
	}

	/**
	 * Create a {@link ModelExecutionContext} with the model, tools and instructions of
	 * this agent.
	 */
	@Override
	protected ExecutionContext createNestedContext(ExecutionContext parentContext, ExecutionPipeline pipeline,
			String name, ExecutionContextPropagation propagation) {
		return ModelExecutionContext.nested(parentContext, pipeline, name, propagation, this.modelAccessor,
				this.toolsContext, this.instructions);
	}

}
