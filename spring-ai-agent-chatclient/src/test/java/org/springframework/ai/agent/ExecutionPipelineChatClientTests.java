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
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.RunEvent.RunFailedEvent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.model.ModelEvent.ModelCallFailedEvent;
import org.springframework.ai.agent.model.ModelListener;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallFailedEvent;
import org.springframework.ai.agent.tools.ToolListener;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * The interceptors of model and tool calls, and the failure events of
 * {@link ChatClientAgent}s.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class ExecutionPipelineChatClientTests {

	@Test
	void aroundModelCallOfAChatClientAgentShortCircuitsTheModel() {
		ScriptedChatModel chatModel = new ScriptedChatModel();
		Agent<String, String> agent = ChatClientAgent.builder(ChatClient.create(chatModel))
			.interceptor((ModelCallInterceptor) ExecutionPipelineChatClientTests::briefOrCached)
			.build();

		assertThat(agent.result("cached: weather in Paris?").output()).isEqualTo("Cached answer");
		assertThat(chatModel.getPrompts()).isEmpty();
	}

	@Test
	void aroundModelCallOfAChatClientAgentRewritesThePrompt() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Paris is sunny");
		Agent<String, String> agent = ChatClientAgent.builder(ChatClient.create(chatModel))
			.interceptor((ModelCallInterceptor) ExecutionPipelineChatClientTests::briefOrCached)
			.build();

		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("Paris is sunny");
		assertThat(texts(chatModel.lastPrompt().getInstructions())).containsExactly("Weather in Paris?", "Be brief");
	}

	@Test
	void aroundToolCallOfAChatClientAgent() {
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Lyon");
		WeatherTools weatherTools = new WeatherTools();
		ChatClient chatClient = ChatClient.builder(chatModel).defaultTools(weatherTools).build();
		Agent<String, String> agent = ChatClientAgent.builder(chatClient)
			.interceptor((ToolCallInterceptor) (jp, name, arguments,
					ctx) -> jp.proceed(name, arguments.replace("Paris", "Lyon"), ctx) + " (checked)")
			.build();

		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("Sunny in Lyon");
		ToolResponseMessage toolResponse = (ToolResponseMessage) chatModel.lastPrompt().getInstructions().get(2);
		assertThat(toolResponse.getResponses().get(0).responseData()).isEqualTo("\"It's sunny in Lyon\" (checked)");
	}

	@Test
	void failureEventsOfAModelCallOfAChatClientAgent() {
		FailureRecorder recorder = new FailureRecorder();
		Agent<String, String> agent = ChatClientAgent
			.builder(ChatClient.create(new ScriptedChatModel().failure("simulated outage")))
			.enable(recorder)
			.build();

		assertThatExceptionOfType(RunException.class).isThrownBy(() -> agent.result("Weather in Paris?").output());
		assertThat(recorder.events).containsExactly("llm: simulated outage", "agent: RunException");
		assertThat(recorder.runFailures).singleElement()
			.satisfies(error -> assertThat(error).rootCause().hasMessage("simulated outage"));
	}

	/**
	 * Answer prompts starting with {@code cached:} without calling the model, and ask the
	 * model to be brief otherwise.
	 */
	private static ChatResponse briefOrCached(ModelCallInterceptor.Joinpoint jp, Prompt prompt, ExecutionContext ctx) {
		if (prompt.getUserMessage().getText().startsWith("cached:")) {
			return new ChatResponse(List.of(new Generation(new AssistantMessage("Cached answer"))));
		}
		List<Message> messages = new ArrayList<>(prompt.getInstructions());
		messages.add(new UserMessage("Be brief"));
		Prompt brief = prompt.mutate().messages(messages).build();
		return jp.proceed(brief, ctx);
	}

	private static List<String> texts(List<Message> messages) {
		return messages.stream().map(Message::getText).toList();
	}

	/**
	 * Records the failure events, and the failures of the run.
	 */
	private static final class FailureRecorder implements Feature {

		private final List<String> events = new CopyOnWriteArrayList<>();

		private final List<RunException> runFailures = new CopyOnWriteArrayList<>();

		@Override
		public void install(ExecutionPipeline.Builder pipeline) {
			pipeline.installListener(new ModelListener() {

				@Override
				public void onModelCallFailed(ModelCallFailedEvent event) {
					FailureRecorder.this.events.add("llm: " + event.error().getMessage());
				}

			});
			pipeline.installListener(new ToolListener() {

				@Override
				public void onToolCallFailed(ToolCallFailedEvent event) {
					FailureRecorder.this.events
						.add("tool " + event.name() + "(" + event.arguments() + "): " + event.error().getMessage());
				}

			});
			pipeline.installListener(new RunListener() {

				@Override
				public void onRunFailed(RunFailedEvent event) {
					FailureRecorder.this.events.add("agent: " + event.error().getClass().getSimpleName());
					FailureRecorder.this.runFailures.add(event.error());
				}

			});
		}

	}

}
