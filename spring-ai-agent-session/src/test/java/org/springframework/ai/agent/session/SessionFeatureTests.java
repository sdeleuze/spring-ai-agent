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

package org.springframework.ai.agent.session;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.conversation.ConversationInterceptor;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Only the main conversation of a run is kept in the session: a subagent with a
 * {@link ExecutionContextPropagation#FORKED forked} conversation sees what the parent
 * said, one with an {@link ExecutionContextPropagation#ISOLATED isolated} conversation
 * starts fresh, and neither the parent nor the session see their messages.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class SessionFeatureTests {

	private final SessionService sessions = DefaultSessionService.builder()
		.sessionRepository(InMemorySessionRepository.builder().build())
		.build();

	@Test
	void nestedAgents() {
		ScriptedChatModel packerModel = new ScriptedChatModel().reply("Hiking boots and a raincoat");
		ScriptedChatModel strangerModel = new ScriptedChatModel().reply("I have no idea");
		Agent<String, String> packer = ModelGraphAgent.builder(ToolCallLoop.create(), packerModel).build();
		Agent<String, String> stranger = ModelGraphAgent.builder(ToolCallLoop.create(), strangerModel).build();

		Node<String, String> brief = AgentNodes.contributeMessage("brief", String.class,
				text -> new UserMessage("Trip brief: " + text));
		Node<String, String> pack = AgentNodes.subAgent("packer", packer, ExecutionContextPropagation.FORKED);
		Node<String, String> ask = AgentNodes.subAgent("stranger", stranger, ExecutionContextPropagation.ISOLATED);
		Node<String, String> conversation = AgentNodes.builder("conversation")
			.inputType(String.class)
			.outputType(String.class)
			.action((text, ctx) -> String.join(" | ", texts(ctx.getConversation().getMessages())))
			.build();
		Graph<String, String> graph = Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, brief)
				.transformingEdge(brief, pack, text -> "In one sentence, what should I pack?")
				.transformingEdge(pack, ask, text -> "In one sentence, where am I going?")
				.edge(ask, conversation)
				.edge(conversation, g.end));
		Agent<String, String> parent = GraphAgent.builder(graph)
			.enable(SessionFeature.builder(this.sessions).build())
			.build();

		// The parent only sees its own messages at the end
		assertThat(parent
			.result("Paris, one week in October, hiking on the weekend.", RunIdentification.forSession("plan-1"))
			.output()).isEqualTo("Trip brief: Paris, one week in October, hiking on the weekend.");
		// The packer saw the brief, the stranger did not
		assertThat(texts(packerModel.lastPrompt().getInstructions())).containsExactly(
				"Trip brief: Paris, one week in October, hiking on the weekend.",
				"In one sentence, what should I pack?");
		assertThat(texts(strangerModel.lastPrompt().getInstructions()))
			.containsExactly("In one sentence, where am I going?");
		// Only the main conversation is kept in the session
		assertThat(texts(this.sessions.getActiveMessages("plan-1")))
			.containsExactly("Trip brief: Paris, one week in October, hiking on the weekend.");
	}

	@Test
	void resultOfARunContinuingASessionHasItsHistory() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Paris is lovely").reply("Pack an umbrella");
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.enable(SessionFeature.builder(this.sessions).build())
			.build();
		agent.result("I am going to Paris", RunIdentification.forSession("trip-1"));

		AgentRunResult<String> result = agent.result("What should I pack?", RunIdentification.forSession("trip-1"));

		assertThat(texts(result.messages())).containsExactly("I am going to Paris", "Paris is lovely",
				"What should I pack?", "Pack an umbrella");
	}

	@Test
	void failedRunLeavesTheSessionUnchanged() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Paris is lovely")
			.replyWithToolCall("getWeather", "{\"city\":\"Paris\"}")
			.failure("model down")
			.reply("Pack an umbrella");
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.tools(new WeatherTools())
			.enable(SessionFeature.builder(this.sessions).build())
			.build();
		agent.result("I am going to Paris", RunIdentification.forSession("trip-1"));

		// Failing after the tool call: neither the call nor its result are kept
		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> agent.result("What is the weather?", RunIdentification.forSession("trip-1")));
		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("I am going to Paris",
				"Paris is lovely");

		agent.result("What should I pack?", RunIdentification.forSession("trip-1"));
		assertThat(texts(chatModel.lastPrompt().getInstructions())).containsExactly("I am going to Paris",
				"Paris is lovely", "What should I pack?");
	}

	@Test
	void concurrentRunsAreBothKept() {
		RunIdentification first = RunIdentification.forSession("trip-1");
		Agent<String, String> other = agent(new ScriptedChatModel().reply("Pack an umbrella"));
		Agent<String, String> agent = agentRunning(
				() -> other.result("What should I pack?", RunIdentification.forSession("trip-1")),
				new ScriptedChatModel().reply("Paris is lovely"));

		assertThat(texts(agent.result("I am going to Paris", first).messages())).containsExactly("I am going to Paris",
				"Paris is lovely");

		// In the order the runs complete, without mixing their messages
		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("What should I pack?",
				"Pack an umbrella", "I am going to Paris", "Paris is lovely");
	}

	@Test
	void sessionCompactedWhileARunExecutes() {
		agent(new ScriptedChatModel().reply("Paris is lovely")).result("I am going to Paris",
				RunIdentification.forSession("trip-1"));
		agent(new ScriptedChatModel().reply("Pack an umbrella")).result("What should I pack?",
				RunIdentification.forSession("trip-1"));
		Agent<String, String> agent = agentRunning(
				() -> this.sessions.compact("trip-1", request -> true,
						WindowCompactionStrategy.builder().lastTurns(1).build()),
				new ScriptedChatModel().reply("Take the train"));

		agent.result("How do I get there?", RunIdentification.forSession("trip-1"));

		// The messages of the run are neither lost nor stored twice
		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("What should I pack?",
				"Pack an umbrella", "How do I get there?", "Take the train");
	}

	@Test
	void messagesOfARunAreAppendedAtOnce() {
		AtomicInteger appends = new AtomicInteger();
		// Another writer gets in between the first time
		SessionService contended = intercept(this.sessions, (method, args, proceed) -> {
			if (method.getName().equals("appendEvents") && appends.incrementAndGet() == 1) {
				this.sessions.appendMessage("trip-1", new UserMessage("Hello"));
			}
			return proceed.call();
		});
		Agent<String, String> agent = ModelGraphAgent
			.builder(ToolCallLoop.create(), new ScriptedChatModel().reply("Paris is lovely"))
			.enable(SessionFeature.builder(contended).build())
			.build();

		agent.result("I am going to Paris", RunIdentification.forSession("trip-1"));

		assertThat(appends).hasValue(2);
		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("Hello", "I am going to Paris",
				"Paris is lovely");
		assertThat(this.sessions.getEventVersion("trip-1")).isEqualTo(2);
	}

	@Test
	void messagesThatCannotBeAppendedFailTheRun() {
		SessionService contended = intercept(this.sessions,
				(method, args, proceed) -> method.getName().equals("appendEvents") ? false : proceed.call());
		Agent<String, String> agent = ModelGraphAgent
			.builder(ToolCallLoop.create(), new ScriptedChatModel().reply("Paris is lovely"))
			.enable(SessionFeature.builder(contended).build())
			.build();

		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> agent.result("I am going to Paris", RunIdentification.forSession("trip-1")))
			.havingCause()
			.withMessage("The messages of the run could not be appended to session 'trip-1': it kept changing");
		assertThat(this.sessions.getActiveMessages("trip-1")).isEmpty();
	}

	@Test
	void sessionIsCompactedAfterACompletedRun() {
		ScriptedChatModel chatModel = new ScriptedChatModel().reply("Paris is lovely")
			.reply("Pack an umbrella")
			.failure("model down");
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.enable(SessionFeature.builder(this.sessions)
				.compaction(new TurnCountTrigger(1), WindowCompactionStrategy.builder().lastTurns(1).build())
				.build())
			.build();

		agent.result("I am going to Paris", RunIdentification.forSession("trip-1"));
		agent.result("What should I pack?", RunIdentification.forSession("trip-1"));

		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("What should I pack?",
				"Pack an umbrella");
		assertThat(texts(this.sessions.getMessages("trip-1"))).containsExactly("I am going to Paris", "Paris is lovely",
				"What should I pack?", "Pack an umbrella");

		// Not after a failed one
		long version = this.sessions.getEventVersion("trip-1");
		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> agent.result("How do I get there?", RunIdentification.forSession("trip-1")));
		assertThat(this.sessions.getEventVersion("trip-1")).isEqualTo(version);
	}

	@Test
	void failingCompactionDoesNotFailTheRun() {
		Agent<String, String> agent = ModelGraphAgent
			.builder(ToolCallLoop.create(), new ScriptedChatModel().reply("Paris is lovely"))
			.enable(SessionFeature.builder(this.sessions).compaction(request -> true, request -> {
				throw new IllegalStateException("summary failed");
			}).build())
			.build();

		assertThat(agent.result("I am going to Paris", RunIdentification.forSession("trip-1")).output())
			.isEqualTo("Paris is lovely");
		assertThat(texts(this.sessions.getActiveMessages("trip-1"))).containsExactly("I am going to Paris",
				"Paris is lovely");
	}

	@Test
	void onlyAppendingMessagesIsSupported() {
		ConversationInterceptor keepLast = (jp, oldMessages, newMessages, runId) -> jp.proceed(oldMessages,
				newMessages.subList(newMessages.size() - 1, newMessages.size()), runId);
		this.sessions.create(CreateSessionRequest.builder().id("trip-1").build());
		this.sessions.appendMessage("trip-1", new UserMessage("Hello"));
		Agent<String, String> agent = ModelGraphAgent
			.builder(ToolCallLoop.create(), new ScriptedChatModel().reply("Paris is lovely"))
			.interceptor(keepLast)
			.enable(SessionFeature.builder(this.sessions).build())
			.build();

		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> agent.result("I am going to Paris", RunIdentification.forSession("trip-1")))
			.withStackTraceContaining("Only appending messages to a conversation kept in a session is supported");
	}

	@Test
	void onlyOneFeatureCanBeEnabled() {
		Agent<String, String> agent = ModelGraphAgent.builder(ToolCallLoop.create(), new ScriptedChatModel())
			.enable(SessionFeature.builder(this.sessions).build())
			.enable(SessionFeature.builder(this.sessions).checkpointing(true).build())
			.build();

		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> agent.result("hello", RunIdentification.forSession("trip-1")))
			.havingCause()
			.withMessage("Only one SessionFeature can be enabled on an agent");
		assertThat(this.sessions.getEvents("trip-1")).isEmpty();
	}

	@Test
	void runsCannotBeResumedWithoutCheckpointing() {
		Agent<String, String> agent = agent(new ScriptedChatModel());

		assertThatIllegalStateException().isThrownBy(() -> agent.resumeResult(RunIdentification.random(), "yes"))
			.withMessageContaining("requires a feature supporting resumability");
	}

	private Agent<String, String> agent(ScriptedChatModel chatModel) {
		return ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.enable(SessionFeature.builder(this.sessions).build())
			.build();
	}

	/**
	 * An agent executing the given action, once its run started, before calling the
	 * model.
	 */
	private Agent<String, String> agentRunning(Runnable action, ScriptedChatModel chatModel) {
		Node<String, String> node = AgentNodes.builder("action")
			.inputType(String.class)
			.outputType(String.class)
			.action(text -> {
				action.run();
				return text;
			})
			.build();
		return ModelGraphAgent
			.builder(Graph.sequence(node).then(AgentNodes.subgraph("model", ToolCallLoop.create())).build(), chatModel)
			.enable(SessionFeature.builder(this.sessions).build())
			.build();
	}

	/**
	 * Decorate the methods of a session service.
	 */
	static SessionService intercept(SessionService delegate, SessionServiceInterceptor interceptor) {
		return (SessionService) Proxy.newProxyInstance(SessionService.class.getClassLoader(),
				new Class<?>[] { SessionService.class },
				(proxy, method, args) -> interceptor.invoke(method, args, () -> {
					try {
						return method.invoke(delegate, args);
					}
					catch (InvocationTargetException ex) {
						throw (Exception) ex.getCause();
					}
				}));
	}

	private static List<String> texts(List<Message> messages) {
		return messages.stream().map(Message::getText).toList();
	}

	@FunctionalInterface
	interface SessionServiceInterceptor {

		@Nullable Object invoke(Method method, Object[] args, Callable<@Nullable Object> proceed) throws Exception;

	}

}
