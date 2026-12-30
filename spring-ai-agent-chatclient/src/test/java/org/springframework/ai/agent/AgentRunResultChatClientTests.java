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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.Usage;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for the {@link AgentRunResult} of a {@link ChatClientAgent}.
 *
 * @author Sebastien Deleuze
 */
class AgentRunResultChatClientTests {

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

}
