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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.IntNode;
import tools.jackson.databind.node.NullNode;

import org.springframework.ai.agent.serialization.SerializableStorage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class ExecutionContextTests {

	static final AttributeKey<Clock> CLOCK = AttributeKey.of("clock", Clock.class);

	static final AttributeKey<Integer> LIMIT = AttributeKey.of("limit", Integer.class);

	static final SerializableStorage.Key<Integer> SPENT = SerializableStorage.Key.of("spent", Integer.class);

	static final ParameterizedTypeReference<Actor> ACTOR_TYPE = ParameterizedTypeReference.forType(Actor.class);

	static final Clock FIXED = Clock.fixed(Instant.parse("2026-09-10T12:00:00Z"), ZoneOffset.UTC);

	@Test
	void rootContextOfTheRun() {
		ExecutionContext root = TestContexts.root(new RunIdentification("s-1", "r-1"));
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.ISOLATED);
		ExecutionContext subgraph = nested.nested("part");

		assertThat(root.getRoot()).isSameAs(root);
		assertThat(nested.getRoot()).isSameAs(root);
		assertThat(subgraph.getRoot()).isSameAs(root);
	}

	@Test
	void restoreResumeStateOfAnotherType() {
		ExecutionContext context = TestContexts.root(new RunIdentification("s-1", "r-1"));
		assertThat(context.restoreResumeState(OtherResumeState.class)).isNull();
		context.setResumeState(new ResumeState(List.of(), Map.of(), null, NullNode.instance));

		assertThatIllegalStateException().isThrownBy(() -> context.restoreResumeState(OtherResumeState.class))
			.withMessageStartingWith("The resume state of the context at path '' of run")
			.withMessageContaining("is a ResumeState, not a OtherResumeState");
	}

	@Test
	void restoreAResumeStateWithoutConversation() {
		ExecutionContext context = TestContexts.root();
		context.getConversation().reset(List.of(new UserMessage("hello")));
		context.setResumeState(new ParentResumeState(null, Map.of(), null, NullNode.instance, "subgraph",
				new ResumeState(null, Map.of(SPENT.name(), IntNode.valueOf(3)), null, NullNode.instance)));

		context.restoreResumeState(ResumeState.class);
		ExecutionContext subgraph = context.nested("subgraph");
		subgraph.restoreResumeState(ResumeState.class);

		assertThat(context.getConversation().getMessages()).extracting(Message::getText).containsExactly("hello");
		assertThat(subgraph.getStorage().get(SPENT)).isEqualTo(3);
	}

	@Test
	void consumeResumeValueOfTheExpectedType() {
		ExecutionContext context = TestContexts.root();
		Actor actor = new Actor("alice");
		context.setResumeValue(actor);

		assertThat(context.consumeResumeValue(ACTOR_TYPE)).isSameAs(actor);
		assertThat(context.consumeResumeValue(ACTOR_TYPE)).isNull();
	}

	@Test
	void thereCanOnlyBeASingleResumeValue() {
		ExecutionContext root = TestContexts.root();
		root.setResumeValue("of the run");
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.ISOLATED);

		// A resumeValue set by a sub-agent only makes sense if it is derived (by
		// conversion) from
		// the parent resumeValue (which thus should have been consumed). There can only
		// ever be ONE resumeValue
		// for a given run, anywhere in the EC tree
		assertThatThrownBy(() -> nested.setResumeValue("of the subagent")).isInstanceOf(IllegalStateException.class)
			.hasMessage("there is already a pending resumeValue");
	}

	@Test
	void serializedInputValue() {
		ExecutionContext context = TestContexts.root();
		assertThat(context.getSerializedInputValue().isNull()).isTrue();

		context.setInputValue(List.of(new UserMessage("Hello")), new ParameterizedTypeReference<List<Message>>() {
		});
		assertThat(context.getSerializedInputValue().at("/0/type").asString()).isEqualTo("user");

		context.setInputValue(null, ParameterizedTypeReference.forType(String.class));
		assertThat(context.getSerializedInputValue().isNull()).isTrue();
	}

	@Test
	void inputValueRequiresAType() {
		assertThatIllegalArgumentException().isThrownBy(() -> TestContexts.root().setInputValue("Hello", null))
			.withMessage("inputType must not be null");
	}

	@Test
	void primitiveAttributeKeyIsEqualToWrapperAttributeKey() {
		AttributeKey<Integer> limit = AttributeKey.of("limit", int.class);
		assertThat(limit.type()).isEqualTo(Integer.class);
		assertThat(limit).isEqualTo(LIMIT).hasSameHashCodeAs(LIMIT);
	}

	@Test
	void primitiveAttributeKeyCanBeSetAndOverriddenInNestedContext() {
		AttributeKey<Integer> limit = AttributeKey.of("limit", int.class);
		ExecutionContext root = TestContexts.root();
		root.setAttribute(limit, 10);
		assertThat(root.requireAttribute(limit)).isEqualTo(10);

		ExecutionContextPropagation propagation = ExecutionContextPropagation.builder()
			.attributeValue(limit, 5)
			.build();
		ExecutionContext nested = TestContexts.nested(root, "nested", propagation);
		assertThat(nested.requireAttribute(limit)).isEqualTo(5);
		assertThat(root.requireAttribute(limit)).isEqualTo(10);
	}

	@Test
	void attributeIsImmutableOnceSet() {
		ExecutionContext context = TestContexts.root(new RunIdentification("s-1", "r-1"));
		context.setAttribute(CLOCK, FIXED);

		assertThatIllegalStateException().isThrownBy(() -> context.setAttribute(CLOCK, Clock.systemUTC()))
			.withMessageStartingWith("Attribute 'clock' is already set on the context at path '' of run");
		assertThatIllegalStateException().isThrownBy(() -> context.setAttributes(Map.of(CLOCK, ctx -> FIXED)))
			.withMessageStartingWith("Attribute 'clock' is already set");
		assertThat(context.requireAttribute(CLOCK)).isSameAs(FIXED);
		// Still overridable on a nested context, without changing the parent one
		ExecutionContext nested = TestContexts.nested(context, "nested", ExecutionContextPropagation.ISOLATED);
		nested.setAttribute(CLOCK, Clock.systemUTC());
		assertThat(nested.requireAttribute(CLOCK)).isNotSameAs(FIXED);
		assertThat(context.requireAttribute(CLOCK)).isSameAs(FIXED);
	}

	@Test
	void attributeSetTwiceOnANestedContext() {
		ExecutionContext root = TestContexts.root(new RunIdentification("s-1", "r-1"));
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.ISOLATED);
		nested.setAttribute(CLOCK, FIXED);

		// Only the attributes overridden by the context propagation are skipped
		assertThatIllegalStateException()
			.isThrownBy(() -> nested.setAttributes(Map.of(CLOCK, ctx -> Clock.systemUTC())))
			.withMessageStartingWith("Attribute 'clock' is already set on the context at path 'nested/'");
		ExecutionContext subgraph = nested.nested("part");
		subgraph.setAttribute(CLOCK, FIXED);
		assertThatIllegalStateException()
			.isThrownBy(() -> subgraph.setAttributes(Map.of(CLOCK, ctx -> Clock.systemUTC())))
			.withMessageStartingWith("Attribute 'clock' is already set");
	}

	/**
	 * An identity a run acts as.
	 */
	record Actor(String name) {

		/**
		 * The identity of an agent acting on behalf of this one.
		 */
		Actor delegate(String agent) {
			return new Actor(agent + " for " + this.name);
		}

	}

	static class OtherResumeState extends ResumeState {

		OtherResumeState() {
			super(List.of(), Map.of(), null, NullNode.instance);
		}

	}

}
