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
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.model.ModelEvent;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for the model calls of a graph node through its {@link ModelExecutionContext}.
 *
 * @author Sebastien Deleuze
 */
class ModelExecutionContextGraphTests {

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void callModelWithMessagesBuiltByTheCaller(boolean modelStreaming) throws Exception {
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(3, 2).reply("Sunny");
		List<AgentEvent> events = new CopyOnWriteArrayList<>();
		Node<String, String> ask = AgentNodes.builder("ask")
			.inputType(String.class)
			.outputType(String.class)
			.action((question, ctx) -> {
				ChatResponse response = ((ModelExecutionContext) ctx).callModel(List.of(new UserMessage(question)),
						null);
				return response.getResult().getOutput().getText() + " (" + ctx.getConversation().getMessages().size()
						+ " messages)";
			})
			.build();
		Agent<String, String> agent = ModelGraphAgent.builder(graph(ask), chatModel)
			.interceptor((ModelCallInterceptor) (jp, prompt, ctx) -> jp
				.proceed(prompt.augmentUserMessage(message -> message.mutate().text("Weather in Paris?").build()), ctx))
			.listener(AgentListener.of(AgentEvent.class, events::add))
			.build();

		AgentRunResult<String> result = (modelStreaming ? agent.run("Weather?").result() : agent.result("Weather?"));

		// The conversation is left to the caller
		assertThat(result.output()).isEqualTo("Sunny (0 messages)");
		assertThat(chatModel.lastPrompt().getUserMessage().getText()).isEqualTo("Weather in Paris?");
		assertThat(result.usage().getTotalTokens()).isEqualTo(5);
		assertThat(events).filteredOn(ModelEvent.class::isInstance)
			.extracting(event -> event.getClass().getSimpleName())
			.startsWith("ModelCallStartedEvent", "ModelFrameEvent")
			.endsWith("ModelFrameEvent", "ModelCallCompletedEvent");
	}

	private static Graph<String, String> graph(Node<String, String> node) {
		return Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, node).edge(node, g.end));
	}

}
