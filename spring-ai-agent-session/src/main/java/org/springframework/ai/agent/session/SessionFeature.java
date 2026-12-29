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

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.conversation.Conversation;
import org.springframework.ai.agent.conversation.ConversationInterceptor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.CompactionStrategy;
import org.springframework.ai.session.compaction.CompactionTrigger;
import org.springframework.util.Assert;

/**
 * {@link Feature} that keeps the main {@link Conversation} in a session of a
 * {@link SessionService}.
 *
 * <p>
 * Runs with the same {@link RunIdentification#sessionId() session identifier} continue
 * the conversation. The session is restored, or created, when a run starts, and the
 * messages of the run are appended to it, in a single write, once it completes: a run
 * that fails or is interrupted leaves it unchanged. The messages of concurrent runs on
 * the same session are all kept, in the order the runs complete.
 *
 * <p>
 * The conversation can be compacted after each completed run, see
 * {@link Builder#compaction}. Failing to do so does not fail the run.
 *
 * <p>
 * Conversation updates must be append-only. The private conversations of subagents and
 * agent system instructions are not persisted.
 *
 * <p>
 * Enable exactly one instance on the top-level agent: invoking a subagent with this
 * feature enabled fails, since its run hooks would not be invoked.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public final class SessionFeature implements Feature {

	private final SessionService sessionService;

	private final @Nullable CompactionRunHook compactionHook;

	private SessionFeature(Builder builder) {
		this.sessionService = builder.sessionService;
		this.compactionHook = builder.compactionHook;
	}

	/**
	 * Create a builder for a feature keeping conversations in the given service.
	 */
	public static Builder builder(SessionService sessionService) {
		return new Builder(sessionService);
	}

	@Override
	public void install(ExecutionPipeline.Builder pipeline) {
		pipeline.installInterceptor((ConversationInterceptor) SessionFeature::appendOnly);
		pipeline.installHook(new ConversationRunHook(this.sessionService));
		if (this.compactionHook != null) {
			// Invoked after the hook storing the messages of the run
			pipeline.installHook(this.compactionHook);
		}
	}

	private static List<Message> appendOnly(ConversationInterceptor.Joinpoint jp, List<Message> oldMessages,
			List<Message> newMessages, RunIdentification runId) {
		List<Message> messages = jp.proceed(oldMessages, newMessages, runId);
		Assert.state(
				messages.size() >= oldMessages.size() && messages.subList(0, oldMessages.size()).equals(oldMessages),
				"Only appending messages to a conversation kept in a session is supported");
		return messages;
	}

	/**
	 * Builder for {@link SessionFeature}.
	 */
	public static final class Builder {

		private final SessionService sessionService;

		private @Nullable CompactionRunHook compactionHook;

		private Builder(SessionService sessionService) {
			Assert.notNull(sessionService, "sessionService must not be null");
			this.sessionService = sessionService;
		}

		/**
		 * Compact the conversation of the session after each completed run. There is no
		 * compaction by default.
		 * @param trigger decides whether the conversation is compacted
		 * @param strategy compacts the conversation
		 */
		public Builder compaction(CompactionTrigger trigger, CompactionStrategy strategy) {
			Assert.notNull(trigger, "trigger must not be null");
			Assert.notNull(strategy, "strategy must not be null");
			this.compactionHook = new CompactionRunHook(this.sessionService, trigger, strategy);
			return this;
		}

		/**
		 * Create the feature.
		 */
		public SessionFeature build() {
			return new SessionFeature(this);
		}

	}

}
