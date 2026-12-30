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

package org.springframework.ai.agent.conversation;

import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.chat.messages.Message;

/**
 * The events of the {@link Conversation conversations} of a run, dispatched to
 * {@link ConversationListener}s.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public sealed interface ConversationEvent extends AgentEvent {

	/**
	 * A whole message appended to a conversation, like a message sent to the model, its
	 * reply or a tool response, published by the conversation in the order the messages
	 * are appended.
	 *
	 * @param path the path of the context appending the message
	 * @param message the message
	 * @param mainConversation whether the message is appended to the main conversation of
	 * the run, rather than to the private conversation of a subagent or of a parallel
	 * branch
	 */
	record MessageEvent(String path, Message message, boolean mainConversation) implements ConversationEvent {
	}

}
