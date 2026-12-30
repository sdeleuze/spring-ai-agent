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

package org.springframework.ai.agent.model;

import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.model.ModelEvent.ModelCallCompletedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelCallFailedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelCallStartedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelFrameEvent;

/**
 * An {@link AgentListener} notified of the {@link ModelEvent model events} of a run.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public interface ModelListener extends AgentListener<ModelEvent> {

	@Override
	default Class<ModelEvent> eventType() {
		return ModelEvent.class;
	}

	@Override
	default void onEvent(ModelEvent event) {
		if (event instanceof ModelCallStartedEvent started) {
			onModelCallStarted(started);
		}
		else if (event instanceof ModelFrameEvent frame) {
			onModelFrame(frame);
		}
		else if (event instanceof ModelCallCompletedEvent completed) {
			onModelCallCompleted(completed);
		}
		else if (event instanceof ModelCallFailedEvent failed) {
			onModelCallFailed(failed);
		}
	}

	/**
	 * Called when a model call is about to be performed.
	 * @param event the event
	 */
	default void onModelCallStarted(ModelCallStartedEvent event) {
	}

	/**
	 * Called with each content frame of the response of a model call.
	 * @param event the event
	 */
	default void onModelFrame(ModelFrameEvent event) {
	}

	/**
	 * Called when a model call completed.
	 * @param event the event
	 */
	default void onModelCallCompleted(ModelCallCompletedEvent event) {
	}

	/**
	 * Called when a model call failed.
	 * @param event the event
	 */
	default void onModelCallFailed(ModelCallFailedEvent event) {
	}

}
