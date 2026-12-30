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

import java.util.ArrayList;
import java.util.List;

import io.spring.streamsource.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Tests for {@link AgentRunResult}.
 *
 * @author Sebastien Deleuze
 */
class AgentRunResultTests {

	@ParameterizedTest(name = "asynchronous: {0}")
	@ValueSource(booleans = { false, true })
	void resultOfAGraphAgent(boolean asynchronous) throws Exception {
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(10, 5)
			.replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Paris");
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.tools(new WeatherTools())
			.build();
		RunIdentification runId = RunIdentification.random();

		AgentRunResult<String> result = result(agent, "Weather in Paris?", runId, asynchronous);

		assertThat(result.runId()).isEqualTo(runId);
		assertThat(result.output()).isEqualTo("Sunny in Paris");
		assertThat(result.messages()).map(Message::getMessageType)
			.containsExactly(MessageType.USER, MessageType.ASSISTANT, MessageType.TOOL, MessageType.ASSISTANT);
		assertUsage(result.usage(), 20, 10);
	}

	@ParameterizedTest(name = "asynchronous: {0}")
	@ValueSource(booleans = { false, true })
	void resultOfAChatClientAgentCountsEachModelRound(boolean asynchronous) throws Exception {
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(10, 5)
			.replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Paris");
		ChatClient chatClient = ChatClient.builder(chatModel).defaultTools(new WeatherTools()).build();
		Agent<String, String> agent = ChatClientAgent.of(chatClient);

		AgentRunResult<String> result = result(agent, "Weather in Paris?", RunIdentification.random(), asynchronous);

		assertThat(result.output()).isEqualTo("Sunny in Paris");
		assertThat(result.messages()).map(Message::getMessageType)
			.containsExactly(MessageType.USER, MessageType.ASSISTANT, MessageType.TOOL, MessageType.ASSISTANT);
		assertUsage(result.usage(), 20, 10);
	}

	@Test
	void asynchronousRunCompletesWithItsResult() throws Exception {
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(10, 5).reply("Sunny in Paris");
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel).build();
		List<AgentEvent> events = new ArrayList<>();

		try (AgentRun<String> run = agent.run("Weather in Paris?")) {
			Source<AgentEvent> source = run.events();
			while (source.receiveNext()) {
				events.add(source.next());
			}
		}

		assertThat(events).last().isInstanceOfSatisfying(RunCompletedEvent.class, completed -> {
			assertThat(completed.output()).isEqualTo("Sunny in Paris");
			assertThat(completed.result().output()).isEqualTo("Sunny in Paris");
			assertThat(completed.result().messages()).map(Message::getMessageType)
				.containsExactly(MessageType.USER, MessageType.ASSISTANT);
			assertUsage(completed.result().usage(), 10, 5);
		});
	}

	@Test
	void usageIncludesNestedAgents() {
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(7, 3).reply("Sunny in Paris");
		Agent<String, String> researcher = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel).build();
		Node<String, String> research = AgentNodes.subAgent("research", researcher);
		Agent<String, String> agent = GraphAgent.builder(graph(research)).build();

		AgentRunResult<String> result = agent.result("Weather in Paris?");

		assertThat(result.output()).isEqualTo("Sunny in Paris");
		// Only the request and the final answer of the delegated agent reach the main
		// conversation
		assertThat(result.messages()).map(Message::getMessageType)
			.containsExactly(MessageType.USER, MessageType.ASSISTANT);
		assertUsage(result.usage(), 7, 3);
	}

	@Test
	void delegatedSubAgentPublishesItsExchangeOnTheParentPath() throws Exception {
		Agent<String, String> agent = GraphAgent.builder(graph(AgentNodes.subAgent("research", researcher()))).build();
		List<MessageEvent> events = new ArrayList<>();

		try (AgentRun<String> run = agent.run("Weather in Paris?")) {
			Source<AgentEvent> source = run.events();
			while (source.receiveNext()) {
				if (source.next() instanceof MessageEvent event) {
					events.add(event);
				}
			}
		}

		// The private conversation of the subagent, then its exchange appended to the
		// main conversation
		assertThat(events)
			.extracting(MessageEvent::path, event -> event.message().getMessageType(), MessageEvent::mainConversation)
			.containsExactly(tuple("research/", MessageType.USER, false),
					tuple("research/", MessageType.ASSISTANT, false), tuple("research/", MessageType.TOOL, false),
					tuple("research/", MessageType.ASSISTANT, false), tuple("", MessageType.USER, true),
					tuple("", MessageType.ASSISTANT, true));
	}

	@Test
	void messagesOfARunOnlyIncludeTheExchangeOfADelegatedSubAgent() throws Exception {
		Agent<String, String> agent = GraphAgent.builder(graph(AgentNodes.subAgent("research", researcher()))).build();
		List<Message> messages = new ArrayList<>();

		try (AgentRun<String> run = agent.run("Weather in Paris?")) {
			Source<Message> source = run.messages();
			while (source.receiveNext()) {
				messages.add(source.next());
			}
		}

		assertThat(messages).extracting(Message::getMessageType, Message::getText)
			.containsExactly(tuple(MessageType.USER, "Weather in Paris?"),
					tuple(MessageType.ASSISTANT, "Sunny in Paris"));
	}

	private static Agent<String, String> researcher() {
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Paris");
		return ModelGraphAgent.builder(ToolCallLoop.create(), chatModel).tools(new WeatherTools()).build();
	}

	private static AgentRunResult<String> result(Agent<String, String> agent, String input, RunIdentification runId,
			boolean asynchronous) throws Exception {
		if (!asynchronous) {
			return agent.result(input, runId);
		}
		try (AgentRun<String> run = agent.run(input, runId)) {
			return run.result();
		}
	}

	private static void assertUsage(Usage usage, int promptTokens, int completionTokens) {
		assertThat(usage.getPromptTokens()).isEqualTo(promptTokens);
		assertThat(usage.getCompletionTokens()).isEqualTo(completionTokens);
		assertThat(usage.getTotalTokens()).isEqualTo(promptTokens + completionTokens);
	}

	private static Graph<String, String> graph(Node<String, String> node) {
		return Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, node).edge(node, g.end));
	}

}
