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

import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.graph.NodeEvent.NodeCompletedEvent;
import org.springframework.ai.agent.graph.NodeEvent.NodeFailedEvent;
import org.springframework.ai.agent.graph.NodeEvent.NodeStartedEvent;

/**
 * An {@link AgentListener} notified of the {@link NodeEvent node events} of a run, routed
 * to the method handling each of them.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public interface NodeListener extends AgentListener<NodeEvent> {

	@Override
	default Class<NodeEvent> eventType() {
		return NodeEvent.class;
	}

	@Override
	default void onEvent(NodeEvent event) {
		if (event instanceof NodeStartedEvent started) {
			onNodeStarted(started);
		}
		else if (event instanceof NodeCompletedEvent completed) {
			onNodeCompleted(completed);
		}
		else if (event instanceof NodeFailedEvent failed) {
			onNodeFailed(failed);
		}
	}

	/**
	 * Called when a graph node is about to be executed.
	 * @param event the event
	 */
	default void onNodeStarted(NodeStartedEvent event) {
	}

	/**
	 * Called when a graph node completed.
	 * @param event the event
	 */
	default void onNodeCompleted(NodeCompletedEvent event) {
	}

	/**
	 * Called when the execution of a graph node failed.
	 * @param event the event
	 */
	default void onNodeFailed(NodeFailedEvent event) {
	}

}
