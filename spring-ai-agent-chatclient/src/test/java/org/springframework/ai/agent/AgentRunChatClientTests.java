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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.spring.streamsource.Source;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.AgentLifecycleEvent.AgentCompletedEvent;
import org.springframework.ai.agent.AgentLifecycleEvent.AgentStartedEvent;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunStartedEvent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.model.ModelEvent.ModelCallCompletedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelCallStartedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelFrameEvent;
import org.springframework.ai.agent.model.ModelListener;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ReasoningComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextDelta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ToolCallComplete;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.function.FunctionToolCallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Tests for the {@link Agent#run(Object) asynchronous runs} of a {@link ChatClientAgent}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class AgentRunChatClientTests {

	@Test
	void chatClientAgentPublishesOneEventPerFrame() throws Exception {
		Agent<String, String> agent = ChatClientAgent
			.of(ChatClient.create(new ScriptedChatModel().reply("Hello there")));

		List<AgentEvent> events;
		try (AgentRun<String> run = agent.run("Hi")) {
			events = drain(run.events());
		}

		assertThat(events).map(AgentRunChatClientTests::describe)
			.containsExactly("RunStarted", "AgentStarted", "ModelCallStarted", "TextDelta Hello", "TextDelta  there",
					"TextComplete Hello there", "ModelCallCompleted", "Message USER", "Message ASSISTANT",
					"AgentCompleted Hello there", "RunCompleted Hello there");
	}

	@Test
	void chatClientAgentWithoutModelStreamingPublishesOnlyCompleteFrames() throws Exception {
		Agent<String, String> agent = ChatClientAgent
			.of(ChatClient.create(new ScriptedChatModel().reply("Hello there")));

		List<AgentEvent> events;
		try (AgentRun<String> run = agent.run("Hi", newRunId(), false)) {
			events = drain(run.events());
		}

		assertThat(events).map(AgentRunChatClientTests::describe)
			.containsExactly("RunStarted", "AgentStarted", "ModelCallStarted", "TextComplete Hello there",
					"ModelCallCompleted", "Message USER", "Message ASSISTANT", "AgentCompleted Hello there",
					"RunCompleted Hello there");
	}

	@Test
	void toolCallRequestPendingAtTheEndOfAChatClientAgentTurnIsAppendedWithoutResult() {
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}");
		WeatherTools weatherTools = new WeatherTools();
		ChatClient chatClient = ChatClient.builder(chatModel)
			.defaultTools(weatherTools)
			.defaultAdvisors(ToolCallingAdvisor.builder().toolExecutionEligibilityChecker(response -> false).build())
			.build();
		Agent<String, String> agent = ChatClientAgent.of(chatClient);

		AgentRunResult<String> result = agent.result("Weather in Paris?");

		// The tool calls are returned by the client instead of being executed
		assertThat(weatherTools.invocations).hasValue(0);
		assertThatToolCallsHaveNoRecordedResult(result.messages());
	}

	private static void assertThatToolCallsHaveNoRecordedResult(List<Message> messages) {
		assertThat(messages).extracting(Message::getMessageType)
			.containsExactly(MessageType.USER, MessageType.ASSISTANT, MessageType.TOOL);
		assertThat(((ToolResponseMessage) messages.get(2)).getResponses()).extracting(ToolResponse::responseData)
			.containsExactly("No result was recorded for this tool call.");
	}

	@Test
	void chatClientAgentWithModelStreamingNotifiesFeaturesOncePerModelRound() throws Exception {
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Paris");
		ChatClient chatClient = ChatClient.builder(chatModel).defaultTools(new WeatherTools()).build();
		AtomicInteger modelCalls = new AtomicInteger();
		AtomicInteger checkpoints = new AtomicInteger();
		List<ChatResponse> interceptedResponses = new CopyOnWriteArrayList<>();
		Agent<String, String> agent = ChatClientAgent.builder(chatClient).enable(new CountingFeature() {

			@Override
			public void onModelCallStarted(ModelCallStartedEvent event) {
				modelCalls.incrementAndGet();
			}

			@Override
			public ChatResponse aroundModelCall(Joinpoint jp, Prompt prompt, ExecutionContext context) {
				ChatResponse response = jp.proceed(prompt, context);
				interceptedResponses.add(response);
				return response;
			}

		}).listener(AgentListener.of(TurnProgressedEvent.class, event -> checkpoints.incrementAndGet())).build();

		List<AgentEvent> events;
		try (AgentRun<String> run = agent.run("Weather in Paris?")) {
			events = drain(run.events());
		}

		// The input comes after the frames of the first round, as with a graph
		assertThat(events.subList(0, 6)).map(AgentRunChatClientTests::describe)
			.containsExactly("RunStarted", "AgentStarted", "ModelCallStarted", "ToolCallComplete getWeather",
					"ModelCallCompleted", "Message USER");
		assertThat(modelCalls).hasValue(2);
		// The tool call request, then its tool round
		assertThat(checkpoints).hasValue(2);
		// The interceptors see one aggregated response per model round
		assertThat(interceptedResponses).hasSize(2);
		assertThat(interceptedResponses.get(0).hasToolCalls()).isTrue();
		assertThat(interceptedResponses.get(1).getResult().getOutput().getText()).isEqualTo("Sunny in Paris");
	}

	@Test
	void chatClientAgentWithModelStreamingPublishesTheFramesOfAShortCircuitedResponse() throws Exception {
		Agent<String, String> agent = ChatClientAgent.builder(ChatClient.create(new ScriptedChatModel()))
			.interceptor(recordedResponse())
			.build();

		List<AgentEvent> events;
		try (AgentRun<String> run = agent.run("Hi")) {
			events = drain(run.events());
		}

		assertThat(events).map(AgentRunChatClientTests::describe)
			.containsExactly("RunStarted", "AgentStarted", "ModelCallStarted", "ReasoningComplete Thinking",
					"TextComplete Recorded", "ModelCallCompleted", "Message USER", "Message ASSISTANT",
					"AgentCompleted Recorded", "RunCompleted Recorded");
	}

	@Test
	void closeCancelsAChatClientAgentRunDuringATool() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch interrupted = new CountDownLatch(1);
		ToolCallback slowTool = FunctionToolCallback.builder("getWeather", (Map<String, String> arguments) -> {
			started.countDown();
			try {
				Thread.sleep(60_000);
			}
			catch (InterruptedException ex) {
				interrupted.countDown();
				Thread.currentThread().interrupt();
			}
			return "Sunny";
		}).description("Get the weather").inputType(Map.class).build();
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.reply("Sunny in Paris");
		Agent<String, String> agent = ChatClientAgent
			.of(ChatClient.builder(chatModel).defaultToolCallbacks(slowTool).build());

		try (AgentRun<String> run = agent.run("Weather in Paris?")) {
			Source<AgentEvent> events = run.events();
			while (events.receiveNext()) {
				if (events.next() instanceof ToolCallStartedEvent) {
					break;
				}
			}
			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

			assertTimeoutPreemptively(Duration.ofSeconds(5), run::close);
			// The tool runs on a Reactor thread, interrupted when the run cancels the
			// request
			assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
		}
	}

	/**
	 * An interceptor returning a recorded response without proceeding.
	 */
	private static ModelCallInterceptor recordedResponse() {
		AssistantMessage recorded = AssistantMessage.builder()
			.parts(List.of(ReasoningPart.of("Thinking"), TextPart.of("Recorded")))
			.build();
		return (jp, prompt, context) -> new ChatResponse(List.of(new Generation(recorded)));
	}

	private static RunIdentification newRunId() {
		return new RunIdentification(UUID.randomUUID().toString(), UUID.randomUUID().toString());
	}

	private static <T> List<T> drain(Source<T> source) throws Exception {
		List<T> items = new ArrayList<>();
		drainInto(source, items);
		return items;
	}

	private static <T> void drainInto(Source<T> source, List<T> items) throws Exception {
		try (source) {
			while (source.receiveNext()) {
				items.add(source.next());
			}
		}
	}

	private static String describe(AgentEvent event) {
		if (event instanceof RunStartedEvent) {
			return "RunStarted";
		}
		if (event instanceof RunCompletedEvent e) {
			return "RunCompleted " + e.output();
		}
		if (event instanceof AgentStartedEvent) {
			return "AgentStarted";
		}
		if (event instanceof AgentCompletedEvent e) {
			return "AgentCompleted " + e.output();
		}
		if (event instanceof ModelCallStartedEvent) {
			return "ModelCallStarted";
		}
		if (event instanceof ModelCallCompletedEvent) {
			return "ModelCallCompleted";
		}
		if (event instanceof ModelFrameEvent e) {
			if (e.frame() instanceof TextDelta delta) {
				return "TextDelta " + delta.text();
			}
			if (e.frame() instanceof TextComplete complete) {
				return "TextComplete " + complete.text();
			}
			if (e.frame() instanceof ReasoningComplete complete) {
				return "ReasoningComplete " + complete.text();
			}
			if (e.frame() instanceof ToolCallComplete complete) {
				return "ToolCallComplete " + complete.toolCall().name();
			}
		}
		if (event instanceof MessageEvent e) {
			return "Message " + e.message().getMessageType();
		}
		return event.toString();
	}

	/**
	 * A feature that is a listener and an interceptor at once, installing itself as both.
	 */
	private interface CountingFeature extends Feature, ModelListener, ModelCallInterceptor {

		@Override
		default void install(ExecutionPipeline.Builder pipeline) {
			pipeline.installListener(this).installInterceptor(this);
		}

	}

}
