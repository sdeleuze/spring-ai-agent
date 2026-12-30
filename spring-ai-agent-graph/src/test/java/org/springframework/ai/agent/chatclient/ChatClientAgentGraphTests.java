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

package org.springframework.ai.agent.chatclient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentLifecycleEvent.AgentCompletedEvent;
import org.springframework.ai.agent.AgentLifecycleEvent.AgentStartedEvent;
import org.springframework.ai.agent.AgentLifecycleListener;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunStartedEvent;
import org.springframework.ai.agent.RunListener;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.model.ModelEvent.ModelCallStartedEvent;
import org.springframework.ai.agent.model.ModelListener;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
import org.springframework.ai.agent.tools.ToolListener;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link ChatClientAgent} as a subagent of a graph.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class ChatClientAgentGraphTests {

	@Test
	void nestedInGraphSeesOuterMessagesAndReportsToOuterFeatures() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Take sunglasses");
		Agent<String, String> advisor = ChatClientAgent.of(ChatClient.create(chatModel));

		Node<String, String> context = AgentNodes.builder("context")
			.inputType(String.class)
			.outputType(String.class)
			.action((s, ctx) -> {
				ctx.getConversation().appendMessages(ctx, List.of(new UserMessage("I am in Paris, it is sunny")));
				return s;
			})
			.build();
		Graph<String, String> graph = Graph.builder().inputType(String.class).outputType(String.class).build(g -> {
			Node<String, String> advise = AgentNodes.subAgent("advise", advisor);
			g.edge(g.start, context).edge(context, advise).edge(advise, g.end);
		});
		List<String> events = new CopyOnWriteArrayList<>();
		Agent<String, String> agent = GraphAgent.builder(graph).enable(recorder(events)).build();

		assertThat(agent.result("What should I take?").output()).isEqualTo("Take sunglasses");
		assertThat(texts(chatModel.lastPrompt().getInstructions())).containsExactly("I am in Paris, it is sunny",
				"What should I take?");
		assertThat(events).containsExactly("run-started", "agent-started", "agent-started@advise/", "llm",
				"agent-completed@advise/", "agent-completed", "run-completed");
	}

	@Test
	void featuresOfANestedAgentApplyToItsTurnWithoutTheRunEvents() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Take sunglasses");
		List<String> nestedEvents = new CopyOnWriteArrayList<>();
		Agent<String, String> advisor = ChatClientAgent.builder(ChatClient.create(chatModel))
			.enable(recorder(nestedEvents))
			.build();
		Graph<String, String> graph = Graph.builder().inputType(String.class).outputType(String.class).build(g -> {
			Node<String, String> advise = AgentNodes.subAgent("advise", advisor);
			g.edge(g.start, advise).edge(advise, g.end);
		});
		List<String> events = new CopyOnWriteArrayList<>();
		Agent<String, String> agent = GraphAgent.builder(graph).enable(recorder(events)).build();

		assertThat(agent.result("What should I take?").output()).isEqualTo("Take sunglasses");
		assertThat(events).containsExactly("run-started", "agent-started", "agent-started@advise/", "llm",
				"agent-completed@advise/", "agent-completed", "run-completed");
		// A subagent has no run of its own, but an agent lifecycle
		assertThat(nestedEvents).containsExactly("agent-started@advise/", "llm", "agent-completed@advise/");
	}

	@Test
	void replyIsStoredWithItsMetadata() {
		AssistantMessage reply = AssistantMessage.builder()
			.content("Take sunglasses")
			.properties(Map.of("model", "scripted"))
			.build();
		Agent<String, String> advisor = ChatClientAgent.of(ChatClient.create(new ScriptedChatModel().reply(reply)));
		List<Message> outerMessages = new ArrayList<>();
		Node<String, String> check = AgentNodes.builder("check")
			.inputType(String.class)
			.outputType(String.class)
			.action((s, ctx) -> {
				outerMessages.addAll(ctx.getConversation().getMessages());
				return s;
			})
			.build();
		Graph<String, String> graph = Graph.builder().inputType(String.class).outputType(String.class).build(g -> {
			Node<String, String> advise = AgentNodes.subAgent("advise", advisor);
			g.edge(g.start, advise).edge(advise, check).edge(check, g.end);
		});

		assertThat(GraphAgent.builder(graph).build().result("What should I take?").output())
			.isEqualTo("Take sunglasses");
		assertThat(outerMessages).hasSize(2);
		assertThat(outerMessages.get(1).getMetadata()).containsEntry("model", "scripted");
	}

	private static Feature recorder(List<String> events) {
		return new Recorder(events);
	}

	private static List<String> texts(List<Message> messages) {
		return messages.stream().map(Message::getText).toList();
	}

	/**
	 * Records the run, agent lifecycle, model call and tool call events.
	 */
	private record Recorder(List<String> events) implements Feature {

		@Override
		public void install(ExecutionPipeline.Builder pipeline) {
			pipeline.installListener(new RunListener() {

				@Override
				public void onRunStarted(RunStartedEvent event) {
					Recorder.this.events.add("run-started");
				}

				@Override
				public void onRunCompleted(RunCompletedEvent event) {
					Recorder.this.events.add("run-completed");
				}

			});
			pipeline.installListener(new AgentLifecycleListener() {

				@Override
				public void onAgentStarted(AgentStartedEvent event) {
					Recorder.this.events.add("agent-started" + (event.path().isEmpty() ? "" : "@" + event.path()));
				}

				@Override
				public void onAgentCompleted(AgentCompletedEvent event) {
					Recorder.this.events.add("agent-completed" + (event.path().isEmpty() ? "" : "@" + event.path()));
				}

			});
			pipeline.installListener(new ModelListener() {

				@Override
				public void onModelCallStarted(ModelCallStartedEvent event) {
					Recorder.this.events.add("llm");
				}

			});
			pipeline.installListener(new ToolListener() {

				@Override
				public void onToolCallStarted(ToolCallStartedEvent event) {
					Recorder.this.events.add("tool:" + event.name());
				}

			});
		}

	}

}
