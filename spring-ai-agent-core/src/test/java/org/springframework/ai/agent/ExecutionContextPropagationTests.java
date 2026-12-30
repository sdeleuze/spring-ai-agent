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

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.ai.agent.model.SimpleModelAccessor;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.metadata.DefaultUsage;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class ExecutionContextPropagationTests {

	static final AttributeKey<String> TENANT = AttributeKey.of("tenant", String.class);

	@Test
	void delegatedConversationGetsTheRequestAndFinalAnswerOfTheNestedRun() {
		ExecutionContext root = TestContexts.root();
		root.getConversation().appendMessages(root, List.of(new UserMessage("context")));
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.DELEGATED);
		nested.getConversation()
			.appendMessages(nested, List.of(new SystemMessage("nested instructions"), new UserMessage("question"),
					AssistantMessage.builder()
						.content("")
						.toolCalls(List.of(new ToolCall("1", "function", "weather", "{}")))
						.build(),
					ToolResponseMessage.builder().responses(List.of(new ToolResponse("1", "weather", "sunny"))).build(),
					new AssistantMessage("answer")));

		ExecutionContextPropagation.DELEGATED.complete(nested);

		// Neither the system messages nor the tool exchanges of the nested run reach the
		// parent
		assertThat(texts(root.getConversation().getMessages())).containsExactly("context", "question", "answer");
	}

	static Stream<ExecutionContextPropagation> subagentStartsWithoutTheReasoningOfItsParent() {
		return Stream.of(ExecutionContextPropagation.DELEGATED, ExecutionContextPropagation.FORKED,
				ExecutionContextPropagation.builder()
					.messages(parent -> parent.getConversation().getMessages())
					.build());
	}

	@ParameterizedTest
	@MethodSource
	void subagentStartsWithoutTheReasoningOfItsParent(ExecutionContextPropagation propagation) {
		ExecutionContext root = TestContexts.root();
		AssistantMessage answer = AssistantMessage.builder()
			.parts(List.of(ReasoningPart.of("thinking"), TextPart.of("answer")))
			.properties(Map.of("id", "42"))
			.build();
		root.getConversation().appendMessages(root, List.of(new UserMessage("question"), answer));

		ExecutionContext nested = TestContexts.nested(root, "nested", propagation);

		List<Message> messages = nested.getConversation().getMessages();
		assertThat(texts(messages)).containsExactly("question", "answer");
		assertThat(messages.get(1).getMetadata()).containsEntry("id", "42");
		assertThat(((AssistantMessage) messages.get(1)).getReasoning()).isEmpty();
		assertThat(root.getConversation().getMessages()).containsExactly(messages.get(0), answer);
	}

	@Test
	void parallelBranchKeepsTheReasoningOfItsAgent() {
		ExecutionContext root = TestContexts.root();
		AssistantMessage answer = AssistantMessage.builder()
			.parts(List.of(ReasoningPart.of("thinking"), TextPart.of("answer")))
			.build();
		root.getConversation().appendMessages(root, List.of(new UserMessage("question"), answer));

		ExecutionContext branch = root.nested("branch", ExecutionContextPropagation.FORKED);

		assertThat(branch.getConversation().getMessages())
			.containsExactlyElementsOf(root.getConversation().getMessages());
	}

	@Test
	void parallelBranchSharesThePipelineAndAttributesButNotTheConversation() {
		ExecutionPipeline pipeline = ExecutionPipeline.builder().installHook(new RunHook() {
		}).build();
		ExecutionContext root = ExecutionContext.root(RunIdentification.random(), pipeline);
		root.setAttribute(TENANT, "acme");
		root.getConversation().appendMessages(root, List.of(new UserMessage("context")));

		ExecutionContext forked = root.nested("reviews[security]", ExecutionContextPropagation.FORKED);
		ExecutionContext isolated = root.nested("reviews[style]", ExecutionContextPropagation.ISOLATED);
		ExecutionContext overriding = root.nested("reviews[perf]",
				ExecutionContextPropagation.builder().attributeValue(TENANT, "other").build());
		forked.getConversation().appendMessages(forked, List.of(new UserMessage("private")));

		assertThat(forked.getPipeline()).isSameAs(pipeline);
		assertThat(forked.getPath()).isEqualTo("reviews[security]/");
		assertThat(forked.getAttribute(TENANT)).isEqualTo("acme");
		assertThat(overriding.getAttribute(TENANT)).isEqualTo("other");
		assertThat(texts(forked.getConversation().getMessages())).containsExactly("context", "private");
		assertThat(texts(isolated.getConversation().getMessages())).isEmpty();
		assertThat(texts(root.getConversation().getMessages())).containsExactly("context");
	}

	@Test
	void parallelBranchOfAModelContextKeepsItsModelAndTools() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("answer");
		ModelExecutionContext root = ModelExecutionContext.root(RunIdentification.random(), TestContexts.EMPTY_PIPELINE,
				new SimpleModelAccessor(chatModel), List.of());

		ModelExecutionContext branch = root.nested("race[a]", ExecutionContextPropagation.ISOLATED);

		assertThat(branch.call(new UserMessage("question")).getText()).isEqualTo("answer");
		assertThat(texts(root.getConversation().getMessages())).isEmpty();
	}

	@Test
	void modelStreamingIsSharedByTheContextsOfTheRun() {
		ExecutionContext root = ExecutionContext.root(RunIdentification.random(), TestContexts.EMPTY_PIPELINE, true);
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.ISOLATED);

		assertThat(nested.isModelStreaming()).isTrue();
		assertThat(nested.nested("part").isModelStreaming()).isTrue();
		assertThat(TestContexts.root().isModelStreaming()).isFalse();
	}

	@Test
	void usageIsAddedToTheContextAndItsParents() {
		ExecutionContext root = TestContexts.root();
		ExecutionContext nested = TestContexts.nested(root, "nested", ExecutionContextPropagation.ISOLATED);
		ExecutionContext subgraph = nested.nested("part");
		ExecutionContext sibling = TestContexts.nested(root, "sibling", ExecutionContextPropagation.ISOLATED);

		root.addToUsage(new DefaultUsage(1, 1));
		nested.addToUsage(new DefaultUsage(10, 10));
		subgraph.addToUsage(new DefaultUsage(100, 100));
		sibling.addToUsage(new DefaultUsage(1000, 1000));

		assertThat(root.getUsage()).isEqualTo(new DefaultUsage(1111, 1111));
		assertThat(nested.getUsage()).isEqualTo(new DefaultUsage(110, 110));
		assertThat(subgraph.getUsage()).isEqualTo(new DefaultUsage(100, 100));
		assertThat(sibling.getUsage()).isEqualTo(new DefaultUsage(1000, 1000));
	}

	private static List<String> texts(List<Message> messages) {
		return messages.stream().map(Message::getText).toList();
	}

}
