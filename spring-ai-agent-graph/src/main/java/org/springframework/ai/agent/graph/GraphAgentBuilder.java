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

import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.graph.Graph;

/**
 * Builder for {@link GraphAgent}, obtained with {@link GraphAgent#builder(Graph)}. See
 * {@link ModelGraphAgent#builder(Graph, org.springframework.ai.chat.model.ChatModel)} for
 * a graph whose nodes call a model.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class GraphAgentBuilder<I, O> extends AbstractAgentBuilder<GraphAgentBuilder<I, O>> {

	private final Graph<I, O> graph;

	GraphAgentBuilder(Graph<I, O> graph) {
		this.graph = graph;
	}

	/**
	 * Build an agent without model.
	 * @throws IllegalStateException if the graph contains nodes that need another context
	 * than an {@link ExecutionContext}, like a
	 * {@link org.springframework.ai.agent.ModelExecutionContext}
	 */
	public GraphAgent<I, O> build() {
		GraphAgent.checkContextType(this.graph, ExecutionContext.class,
				": build a ModelGraphAgent with ModelGraphAgent.builder(graph, chatModel) instead");
		return new GraphAgent<>(this.graph, this);
	}

}
