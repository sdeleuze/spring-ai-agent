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

import java.io.IOException;
import java.util.function.Supplier;

import io.spring.streamsource.AbstractSource;
import io.spring.streamsource.Source;
import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.chat.messages.Message;

/**
 * The whole {@link Message messages} appended to the main conversation of a run, one per
 * {@link MessageEvent} whose {@link MessageEvent#mainConversation()} is {@code true}: a
 * pull operator on the consumer thread, adding no thread nor queue, which closes the
 * event stream when closed. At the end of a run ending with a
 * {@link RunInterruptedEvent}, the original {@link InteractionRequiredException} is
 * thrown, since ending silently would look like a success, and a failure of the run is
 * thrown as the original {@link RunException}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
final class MessageSource extends AbstractSource<Message> {

	private final Source<AgentEvent> events;

	private final Supplier<@Nullable RuntimeException> outcomeFailure;

	/**
	 * Create a source of the messages of the given events.
	 * @param events the events of the run
	 * @param outcomeFailure the exception the agent threw, once the events ended, or
	 * {@code null} if none
	 */
	MessageSource(Source<AgentEvent> events, Supplier<@Nullable RuntimeException> outcomeFailure) {
		this.events = events;
		this.outcomeFailure = outcomeFailure;
	}

	@Override
	protected @Nullable Message receiveItem() throws IOException, InterruptedException {
		// A loop rather than a map, since null means the end of the stream
		try {
			while (this.events.receiveNext()) {
				if (this.events.next() instanceof MessageEvent message && message.mainConversation()) {
					return message.message();
				}
			}
		}
		catch (RuntimeException ex) {
			RuntimeException failure = this.outcomeFailure.get();
			throw (failure != null ? failure : ex);
		}
		RuntimeException failure = this.outcomeFailure.get();
		if (failure != null) {
			throw failure;
		}
		return null;
	}

	@Override
	protected void handleClose(@Nullable Throwable failure) {
		this.events.close();
	}

}
