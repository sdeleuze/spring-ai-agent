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

package org.springframework.ai.agent;

import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunFailedEvent;
import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;
import org.springframework.ai.agent.RunEvent.RunStartedEvent;

/**
 * An {@link AgentListener} notified of the {@link RunEvent lifecycle events} of a run,
 * published for its top-level agent only.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public interface RunListener extends AgentListener<RunEvent> {

	@Override
	default Class<RunEvent> eventType() {
		return RunEvent.class;
	}

	/**
	 * Dispatch the event to the method of this listener handling it.
	 */
	@Override
	default void onEvent(RunEvent event) {
		if (event instanceof RunStartedEvent started) {
			onRunStarted(started);
		}
		else if (event instanceof RunCompletedEvent completed) {
			onRunCompleted(completed);
		}
		else if (event instanceof RunFailedEvent failed) {
			onRunFailed(failed);
		}
		else if (event instanceof RunInterruptedEvent interrupted) {
			onRunInterrupted(interrupted);
		}
	}

	/**
	 * Called when a run starts or is resumed.
	 * @param event the event
	 */
	default void onRunStarted(RunStartedEvent event) {
	}

	/**
	 * Called when a run completes.
	 * @param event the event
	 */
	default void onRunCompleted(RunCompletedEvent event) {
	}

	/**
	 * Called when a run fails.
	 * @param event the event
	 */
	default void onRunFailed(RunFailedEvent event) {
	}

	/**
	 * Called when a run is interrupted by an {@link InteractionRequiredException}.
	 * @param event the event
	 */
	default void onRunInterrupted(RunInterruptedEvent event) {
	}

}
