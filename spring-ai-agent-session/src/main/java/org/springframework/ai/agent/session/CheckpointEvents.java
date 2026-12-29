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

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ValueNode;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ParentResumeState;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.conversation.Conversation;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.EventType;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;

/**
 * The events holding the checkpoints of the runs of a session.
 *
 * <p>
 * Only the newest one matters: it holds the {@link ResumeState} its run resumes from, or
 * no state once the run completed. The state does not hold the main conversation, whose
 * messages are events of the session.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
final class CheckpointEvents {

	static final EventType TYPE = EventType.of("AGENT.CHECKPOINT");

	/**
	 * The payload key of the {@link RunIdentification#runId() run identifier}. The
	 * session identifier is the one of the event.
	 */
	static final String RUN_ID = "runId";

	/**
	 * The payload key of the state, absent once the run completed. The state is written
	 * as a string of JSON, since the JDBC session repository reads the decimal numbers of
	 * a payload as doubles, which can change the ones of the state.
	 */
	static final String STATE = "state";

	private static final EventFilter NEWEST = EventFilter.builder().eventTypes(Set.of(TYPE)).lastN(1).build();

	private static final JsonMapper JSON_MAPPER = JsonMapper.builder()
		.enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.nodeFactory(new LosslessJsonNodeFactory())
		.build();

	private CheckpointEvents() {
	}

	/**
	 * Create the checkpoint of a run whose turn progressed on the given context.
	 */
	static SessionEvent progress(ExecutionContext context) {
		return create(context.getRunId(), captureState(context));
	}

	/**
	 * Create the checkpoint of a completed run, which has nothing to resume.
	 */
	static SessionEvent completion(RunIdentification runId) {
		return create(runId, null);
	}

	static SessionEvent create(RunIdentification runId, @Nullable ResumeState state) {
		SessionEvent.Builder event = SessionEvent.builder()
			.sessionId(runId.sessionId())
			.type(TYPE)
			.payload(RUN_ID, runId.runId());
		if (state != null) {
			event.payload(STATE, JSON_MAPPER.writerFor(ResumeState.class).writeValueAsString(state));
		}
		return event.build();
	}

	/**
	 * Return the state the given run resumes from, or {@code null} if the newest
	 * checkpoint of its session is the one of another run or of its completion, or if
	 * there is none.
	 */
	static @Nullable ResumeState findState(SessionService sessionService, RunIdentification runId) {
		List<SessionEvent> newest = sessionService.getEvents(runId.sessionId(), NEWEST);
		if (newest.isEmpty() || !runId.runId().equals(newest.get(0).getPayload().get(RUN_ID))) {
			return null;
		}
		return readState(newest.get(0));
	}

	/**
	 * Return the state of the given checkpoint, or {@code null} for the one of a
	 * completed run.
	 */
	static @Nullable ResumeState readState(SessionEvent checkpoint) {
		Object state = checkpoint.getPayload().get(STATE);
		return (state != null) ? JSON_MAPPER.readValue((String) state, ResumeState.class) : null;
	}

	/**
	 * The states of the given context and of its parents, from the root one.
	 */
	private static ResumeState captureState(ExecutionContext context) {
		ResumeState state = new ResumeState(privateConversation(context), context.getStorage().toSerializedForm(),
				context.getUsage(), input(context));
		ExecutionContext child = context;
		for (ExecutionContext parent = child.getParent(); parent != null; parent = child.getParent()) {
			// The path of the child is the one of its parent followed by its name and '/'
			String childName = child.getPath().substring(parent.getPath().length(), child.getPath().length() - 1);
			state = new ParentResumeState(privateConversation(parent), parent.getStorage().toSerializedForm(),
					parent.getUsage(), input(parent), childName, state);
			child = parent;
		}
		return state;
	}

	/**
	 * The conversation of a subagent, or {@code null} if it is held elsewhere: by the
	 * session for the root context, or by the parent level for a subgraph.
	 */
	private static @Nullable List<JsonNode> privateConversation(ExecutionContext context) {
		Conversation conversation = context.getConversation();
		boolean isPrivate = (context.getParent() != null && conversation.getContext() == context);
		return isPrivate ? conversation.toSerializedForm(context.getJsonMapper()) : null;
	}

	/**
	 * The input of the given context, or JSON {@code null} if it was resumed without one,
	 * like the root context of a run started by a resume call.
	 */
	private static JsonNode input(ExecutionContext context) {
		Object input = context.getInputValue();
		return (input != null) ? context.getJsonMapper().valueToTree(input) : context.getJsonMapper().nullNode();
	}

	/**
	 * Keeps a decimal number as a {@code double} when that loses neither its precision
	 * nor its scale, so that a {@code Double} restored without a declared type, like a
	 * map value, does not become a {@link BigDecimal}.
	 */
	private static final class LosslessJsonNodeFactory extends JsonNodeFactory {

		@Override
		public ValueNode numberNode(@Nullable BigDecimal value) {
			if (value != null) {
				double doubleValue = value.doubleValue();
				if (Double.isFinite(doubleValue) && value.equals(BigDecimal.valueOf(doubleValue))) {
					return numberNode(doubleValue);
				}
			}
			return super.numberNode(value);
		}

	}

}
