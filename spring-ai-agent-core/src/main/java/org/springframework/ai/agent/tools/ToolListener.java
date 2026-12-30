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

package org.springframework.ai.agent.tools;

import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallCompletedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallFailedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;

/**
 * An {@link AgentListener} notified of the {@link ToolEvent tool events} of a run.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public interface ToolListener extends AgentListener<ToolEvent> {

	@Override
	default Class<ToolEvent> eventType() {
		return ToolEvent.class;
	}

	@Override
	default void onEvent(ToolEvent event) {
		if (event instanceof ToolCallStartedEvent started) {
			onToolCallStarted(started);
		}
		else if (event instanceof ToolCallCompletedEvent completed) {
			onToolCallCompleted(completed);
		}
		else if (event instanceof ToolCallFailedEvent failed) {
			onToolCallFailed(failed);
		}
	}

	/**
	 * Called when a tool call is about to be executed.
	 * @param event the event
	 */
	default void onToolCallStarted(ToolCallStartedEvent event) {
	}

	/**
	 * Called when a tool call completed.
	 * @param event the event
	 */
	default void onToolCallCompleted(ToolCallCompletedEvent event) {
	}

	/**
	 * Called when a tool call failed.
	 * @param event the event
	 */
	default void onToolCallFailed(ToolCallFailedEvent event) {
	}

}
