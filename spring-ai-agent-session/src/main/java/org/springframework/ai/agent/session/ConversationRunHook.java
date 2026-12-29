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

package org.springframework.ai.agent.session;

import java.util.List;

import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.util.Assert;

/**
 * {@link RunHook} that restores the conversation of the session when a run starts, and
 * appends the messages of the run to it once it completes.
 *
 * @author Sebastien Deleuze
 * @see SessionFeature
 */
final class ConversationRunHook implements RunHook {

	/**
	 * The number of messages restored from the session, followed in the conversation by
	 * the ones of the run. Not compared with the session on completion, since it can be
	 * written or compacted while the run executes.
	 */
	private static final AttributeKey<Integer> RESTORED = AttributeKey
		.of(ConversationRunHook.class.getName() + ".restored", Integer.class);

	/**
	 * How many times appending the messages of a run is attempted while other writers
	 * append to the session.
	 */
	private static final int MAX_ATTEMPTS = 10;

	private final SessionService sessionService;

	ConversationRunHook(SessionService sessionService) {
		this.sessionService = sessionService;
	}

	@Override
	public void onRunStart(ExecutionContext context) {
		Assert.state(context.getAttribute(RESTORED) == null, "Only one SessionFeature can be enabled on an agent");
		String sessionId = context.getRunId().sessionId();
		this.sessionService.findOrCreate(CreateSessionRequest.builder().id(sessionId).build());
		List<Message> messages = this.sessionService.getActiveMessages(sessionId);
		context.getConversation().reset(messages);
		context.setAttribute(RESTORED, messages.size());
	}

	@Override
	public void onRunCompletion(Object output, ExecutionContext context) {
		String sessionId = context.getRunId().sessionId();
		List<Message> messages = context.getConversation().getMessages();
		List<SessionEvent> events = messages.subList(context.requireAttribute(RESTORED), messages.size())
			.stream()
			.map(message -> SessionEvent.builder().sessionId(sessionId).message(message).build())
			.toList();
		if (!events.isEmpty()) {
			append(sessionId, events);
		}
	}

	/**
	 * Append the events in a single write, so that the messages of a run are never stored
	 * in part nor mixed with the ones of another run.
	 */
	private void append(String sessionId, List<SessionEvent> events) {
		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			// The events do not depend on the log, so its version is only used to append
			// all of them at once
			if (this.sessionService.appendEvents(sessionId, events, this.sessionService.getEventVersion(sessionId))) {
				return;
			}
		}
		throw new IllegalStateException(
				"The messages of the run could not be appended to session '" + sessionId + "': it kept changing");
	}

}
