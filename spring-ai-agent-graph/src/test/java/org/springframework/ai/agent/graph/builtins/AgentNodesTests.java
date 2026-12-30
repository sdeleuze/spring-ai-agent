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

package org.springframework.ai.agent.graph.builtins;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.TestContexts;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.agent.model.StructuredResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.tuple;

/**
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class AgentNodesTests {

	@Test
	void actionReceivesExecutionContext() {
		Node<String, String> node = AgentNodes.builder("node")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> input + "@" + ctx.getClass().getSimpleName())
			.build();
		ExecutionContext context = TestContexts.root();

		assertThat(node.getContextType()).isEqualTo(ExecutionContext.class);
		assertThat(node.execute("in", context)).isEqualTo("in@ExecutionContext");
	}

	@Test
	void contributedMessageIsPublished() {
		Node<String, String> node = AgentNodes.contributeMessage("contribute", String.class, UserMessage::new);
		List<MessageEvent> events = new ArrayList<>();
		ExecutionPipeline pipeline = ExecutionPipeline.builder()
			.installListener(AgentListener.of(MessageEvent.class, events::add))
			.build();

		pipeline.withListeners(
				p -> node.execute("hello", ExecutionContext.root(RunIdentification.random(), p).nested("sub")));

		assertThat(events)
			.extracting(MessageEvent::path, event -> event.message().getText(), MessageEvent::mainConversation)
			.containsExactly(tuple("sub/", "hello", true));
	}

	@Test
	void actionWithModelNeedsModelExecutionContext() {
		Node<String, String> node = AgentNodes.builder("node")
			.inputType(String.class)
			.outputType(String.class)
			.actionWithModel((input, ctx) -> input + ctx.getClass().getSimpleName())
			.build();
		ExecutionContext context = TestContexts.root();

		assertThat(node.getContextType()).isEqualTo(ModelExecutionContext.class);
		assertThatIllegalArgumentException().isThrownBy(() -> node.execute("in", context));
	}

	@Test
	void inheritedActionsStayAvailable() {
		Node<String, Integer> withoutContext = AgentNodes.builder("a")
			.inputType(String.class)
			.outputType(Integer.class)
			.action(String::length)
			.build();
		Node<String, Integer> withCustomContext = AgentNodes.builder("b")
			.inputType(new ParameterizedTypeReference<String>() {
			})
			.outputType(Integer.class)
			.action(List.class, (input, ctx) -> ctx.size())
			.build();

		assertThat(withoutContext.getContextType()).isEqualTo(Object.class);
		assertThat(withoutContext.execute("abc", new Object())).isEqualTo(3);
		assertThat(withCustomContext.getContextType()).isEqualTo(List.class);
	}

	@Test
	void callModelStructuredCorrectlyCapturesType() {
		Node<String, StructuredResponse<Foo>> usingClass = AgentNodes.callModelStructured("node", Foo.class);

		assertThat(usingClass.getOutputType()).isEqualTo(new ParameterizedTypeReference<StructuredResponse<Foo>>() {
		});

		Node<String, StructuredResponse<List<Foo>>> usingPTR = AgentNodes.callModelStructured("node",
				new ParameterizedTypeReference<>() {
				});

		assertThat(usingPTR.getOutputType()).isEqualTo(new ParameterizedTypeReference<StructuredResponse<List<Foo>>>() {
		});
	}

	record Foo(String a, int b) {
	}

}
