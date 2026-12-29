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

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.conversation.Conversation;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.util.Assert;

/**
 * Tracks which messages of the main {@link Conversation} of a run, restored from its
 * session, are not stored in this session yet.
 *
 * <p>
 * It counts the messages of the run itself, rather than comparing with the ones of the
 * session, which can be written or compacted while the run executes.
 *
 * @author Sebastien Deleuze
 */
final class ConversationTracker {

	private static final AttributeKey<ConversationTracker> KEY = AttributeKey.of(ConversationTracker.class.getName(),
			ConversationTracker.class);

	private final String sessionId;

	private final Conversation conversation;

	/**
	 * The number of messages of the conversation which come from the session or are
	 * already stored in it.
	 */
	private int stored;

	private ConversationTracker(String sessionId, Conversation conversation) {
		this.sessionId = sessionId;
		this.conversation = conversation;
		this.stored = conversation.getMessages().size();
	}

	/**
	 * Assert that no other feature restored the conversation of the run.
	 */
	static void assertNotRestored(ExecutionContext context) {
		Assert.state(context.getAttribute(KEY) == null, "Only one SessionFeature can be enabled on an agent");
	}

	/**
	 * Restore the conversation of the session of the run on the given root context, and
	 * start tracking it.
	 */
	static void restore(SessionService sessionService, ExecutionContext context) {
		String sessionId = context.getRunId().sessionId();
		context.getConversation().reset(sessionService.getActiveMessages(sessionId));
		context.setAttribute(KEY, new ConversationTracker(sessionId, context.getConversation()));
	}

	/**
	 * Return the tracker of the main conversation of the run of the given context.
	 */
	static ConversationTracker of(ExecutionContext context) {
		return context.getRoot().requireAttribute(KEY);
	}

	/**
	 * Return the events of the messages to store, in a new list, empty if there are none.
	 */
	List<SessionEvent> eventsToStore() {
		List<Message> messages = this.conversation.getMessages();
		Assert.state(messages.size() >= this.stored,
				() -> "Messages were removed from the conversation of session '" + this.sessionId + "'");
		List<SessionEvent> events = new ArrayList<>();
		for (Message message : messages.subList(this.stored, messages.size())) {
			events.add(SessionEvent.builder().sessionId(this.sessionId).message(message).build());
		}
		return events;
	}

	/**
	 * Tell that all the messages of the conversation are stored.
	 */
	void markStored() {
		this.stored = this.conversation.getMessages().size();
	}

}
