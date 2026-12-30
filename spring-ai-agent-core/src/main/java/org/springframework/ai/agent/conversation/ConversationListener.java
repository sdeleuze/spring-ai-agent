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

import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;

/**
 * An {@link AgentListener} notified of the {@link ConversationEvent conversation events}
 * of a run.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public interface ConversationListener extends AgentListener<ConversationEvent> {

	@Override
	default Class<ConversationEvent> eventType() {
		return ConversationEvent.class;
	}

	@Override
	default void onEvent(ConversationEvent event) {
		if (event instanceof MessageEvent message) {
			onMessage(message);
		}
	}

	/**
	 * Called when a whole message is appended to a conversation of the run, its main
	 * conversation or the private conversation of a subagent or of a parallel branch, see
	 * {@link MessageEvent#mainConversation()}.
	 * @param event the event
	 */
	default void onMessage(MessageEvent event) {
	}

}
