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

import org.springframework.ai.agent.AgentEvent;

/**
 * The events of the execution of graph nodes, dispatched to {@link NodeListener}s. They
 * are published outside the {@link NodeInterceptor}s: they carry the input given to the
 * interceptors and the output they returned, or the exception they threw, including when
 * an interceptor does not proceed.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public sealed interface NodeEvent extends AgentEvent {

	/**
	 * A graph node about to be executed.
	 *
	 * @param path the path of the context of the graph
	 * @param node the node name
	 * @param input the node input
	 */
	record NodeStartedEvent(String path, String node, Object input) implements NodeEvent {
	}

	/**
	 * A graph node that completed.
	 *
	 * @param path the path of the context of the graph
	 * @param node the node name
	 * @param output the node output
	 */
	record NodeCompletedEvent(String path, String node, Object output) implements NodeEvent {
	}

	/**
	 * A graph node whose execution failed, before the exception propagates.
	 *
	 * @param path the path of the context of the graph
	 * @param node the node name
	 * @param input the node input
	 * @param error the exception the execution of the node failed with
	 */
	record NodeFailedEvent(String path, String node, Object input, Exception error) implements NodeEvent {
	}

}
