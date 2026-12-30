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

import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.model.frame.ChatModelFrames;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * The events of the model calls of a run, dispatched to {@link ModelListener}s.
 * <p>
 * A model call publishes a {@link ModelCallStartedEvent}, then its
 * {@link ModelFrameEvent}s, then a {@link ModelCallCompletedEvent} or a
 * {@link ModelCallFailedEvent}. The started, completed and failed events are published
 * outside the {@link ModelCallInterceptor}s: they carry the prompt given to the
 * interceptors and the response they returned, or the exception they threw, even when an
 * interceptor does not proceed.
 * <p>
 * With model streaming, the frames are published as the model streams them: deltas, then
 * the complete frames aggregated from them. They are a preview of the response of the
 * model: deltas are not taken back if the call then fails, and the response returned by
 * the interceptors may differ. Without model streaming, or when the model did not respond
 * successfully, like when an interceptor returned a response without proceeding, the
 * frames are the complete frames of the response returned by the interceptors, see
 * {@link ChatModelFrames#from(ChatResponse)}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public sealed interface ModelEvent extends AgentEvent {

	/**
	 * A model call about to be performed.
	 *
	 * @param path the path of the context of the model call
	 * @param prompt the prompt of the call, as given to the interceptors
	 */
	record ModelCallStartedEvent(String path, Prompt prompt) implements ModelEvent {
	}

	/**
	 * A content frame of the response of a model call: a delta, only with
	 * {@link org.springframework.ai.agent.AgentRun#isModelStreaming() model streaming},
	 * or a complete frame.
	 *
	 * @param path the path of the context of the model call
	 * @param frame the content frame
	 */
	record ModelFrameEvent(String path, ChatModelFrame.Content frame) implements ModelEvent {
	}

	/**
	 * A model call that completed.
	 *
	 * @param path the path of the context of the model call
	 * @param prompt the prompt of the call, as given to the interceptors
	 * @param response the whole response of the call, as returned by the interceptors
	 */
	record ModelCallCompletedEvent(String path, Prompt prompt, ChatResponse response) implements ModelEvent {
	}

	/**
	 * A model call that failed, before the exception propagates.
	 *
	 * @param path the path of the context of the model call
	 * @param prompt the prompt of the call, as given to the interceptors
	 * @param error the exception the call failed with, as thrown by the interceptors
	 */
	record ModelCallFailedEvent(String path, Prompt prompt, Exception error) implements ModelEvent {
	}

}
