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

package org.springframework.ai.agent.serialization;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.content.Media;
import org.springframework.util.MimeTypeUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class MessageModuleTests {

	private final JsonMapper jsonMapper = JsonMapper.builder().addModule(new MessageModule()).build();

	@Test
	void userMessage() {
		assertRoundTrip(UserMessage.builder().text("hello").metadata(Map.of("k", "v")).build());
	}

	@Test
	void systemMessage() {
		assertRoundTrip(new SystemMessage("be nice"));
	}

	@Test
	void assistantMessageWithToolCalls() {
		assertRoundTrip(AssistantMessage.builder()
			.content("let me check")
			.toolCalls(List.of(new ToolCall("call-1", "function", "getWeather", "{\"city\":\"Paris\"}")))
			.build());
	}

	@Test
	void assistantMessageWithoutText() {
		assertRoundTrip(AssistantMessage.builder()
			.toolCalls(List.of(new ToolCall("call-1", "function", "getWeather", "{}")))
			.build());
	}

	@Test
	void toolResponseMessage() {
		assertRoundTrip(ToolResponseMessage.builder()
			.responses(List.of(new ToolResponse("call-1", "getWeather", "\"sunny\"")))
			.build());
	}

	@Test
	void assistantMessageWithReasoning() {
		assertRoundTrip(AssistantMessage.builder().part(ReasoningPart.of("thinking")).content("done").build());
	}

	@Test
	void userMessageWithMedia() {
		assertRoundTrip(UserMessage.builder()
			.text("look")
			.media(List.of(Media.builder().mimeType(MimeTypeUtils.IMAGE_PNG).data(new byte[] { 1, 2 }).build(),
					Media.builder()
						.mimeType(MimeTypeUtils.IMAGE_PNG)
						.data(URI.create("https://example.com/a.png"))
						.build()))
			.build());
	}

	@Test
	void serializesOnlyTheStateMessagesAreCreatedFrom() {
		JsonNode assistant = this.jsonMapper.valueToTree(AssistantMessage.builder()
			.content("let me check")
			.toolCalls(List.of(new ToolCall("call-1", "function", "getWeather", "{}")))
			.build());
		assertThat(assistant.propertyNames()).containsExactlyInAnyOrder("type", "parts", "metadata");
		JsonNode system = this.jsonMapper.valueToTree(new SystemMessage("be nice"));
		assertThat(system.propertyNames()).containsExactlyInAnyOrder("type", "text", "metadata");
	}

	@Test
	void ignoresDerivedProperties() {
		String json = """
				{"type":"user","parts":[{"type":"text","text":"hello","attributes":{}}],"metadata":{},"text":"ignored","media":[]}
				""";
		assertThat(this.jsonMapper.readValue(json, Message.class)).isEqualTo(new UserMessage("hello"));
	}

	@Test
	void roundTripsWhenFailingOnUnknownProperties() {
		JsonMapper strictMapper = JsonMapper.builder()
			.addModule(new MessageModule())
			.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.build();
		for (Message message : List.of(new UserMessage("hello"), new SystemMessage("be nice"),
				AssistantMessage.builder().content("hi").build(),
				ToolResponseMessage.builder()
					.responses(List.of(new ToolResponse("call-1", "getWeather", "\"sunny\"")))
					.build())) {
			String json = strictMapper.writeValueAsString(message);
			assertThat(strictMapper.readValue(json, Message.class)).isEqualTo(message);
		}
	}

	@Test
	void decodesToTheConcreteType() {
		JsonNode json = this.jsonMapper.valueToTree(new UserMessage("hello"));
		assertThat(this.jsonMapper.treeToValue(json, UserMessage.class)).isEqualTo(new UserMessage("hello"));
	}

	private void assertRoundTrip(Message message) {
		JsonNode json = this.jsonMapper.valueToTree(message);
		assertThat(this.jsonMapper.treeToValue(json, Message.class)).isEqualTo(message);
		String text = this.jsonMapper.writeValueAsString(json);
		assertThat(this.jsonMapper.readValue(text, Message.class)).isEqualTo(message);
	}

}
