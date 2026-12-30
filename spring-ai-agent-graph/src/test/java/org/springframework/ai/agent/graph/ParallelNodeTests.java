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

package org.springframework.ai.agent.graph;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import io.spring.streamsource.Source;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunFailedEvent;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.SelectionPolicy;
import org.springframework.ai.agent.graph.NodeEvent.NodeCompletedEvent;
import org.springframework.ai.agent.graph.NodeEvent.NodeFailedEvent;
import org.springframework.ai.agent.graph.NodeEvent.NodeStartedEvent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.model.ModelEvent;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Tests for {@link AgentNodes#parallel(String, List, SelectionPolicy) parallel nodes}.
 *
 * @author Sebastien Deleuze
 */
@Timeout(10)
class ParallelNodeTests {

	/**
	 * Releases the replies still blocked at the end of a test.
	 */
	private final CountDownLatch release = new CountDownLatch(1);

	@AfterEach
	void releaseBlockedReplies() {
		this.release.countDown();
	}

	@Test
	void parallelModelCallsOverlapAndAreReducedInDeclarationOrder() {
		CountDownLatch barrier = new CountDownLatch(3);
		ScriptedChatModel chatModel = new ScriptedChatModel().usage(1, 2)
			.replyWhen("security", barrier(barrier, "secure"))
			.replyWhen("perf", barrier(barrier, "fast"))
			.replyWhen("style", barrier(barrier, "clean"));
		List<NodeEvent> events = new CopyOnWriteArrayList<>();
		Node<String, List<String>> reviews = AgentNodes.parallel("reviews",
				List.of(ask("security", "security"), ask("perf", "perf"), ask("style", "style")),
				SelectionPolicy.all());
		Graph<String, String> graph = Graph.sequence(reviews)
			.transform(results -> String.join("|", results))
			.outputType(String.class)
			.build();
		Agent<String, String> agent = ModelGraphAgent.builder(graph, chatModel)
			.attribute(GraphWalker.MAX_ITERATIONS, ctx -> 20)
			.listener(AgentListener.of(NodeEvent.class, events::add))
			.build();

		AgentRunResult<String> result = agent.result("code");

		assertThat(result.output()).isEqualTo("secure|fast|clean");
		// Forked by default
		assertThat(result.messages()).isEmpty();
		assertThat(result.usage()).isEqualTo(new DefaultUsage(3, 6));
		assertThat(events).filteredOn(NodeStartedEvent.class::isInstance)
			.extracting(event -> event.path() + ((NodeStartedEvent) event).node())
			.containsExactlyInAnyOrder("reviews", "reviews[security]/security", "reviews[perf]/perf",
					"reviews[style]/style");
		assertThat(events).last()
			.isInstanceOfSatisfying(NodeCompletedEvent.class, event -> assertThat(event.node()).isEqualTo("reviews"));
	}

	@Test
	void parallelCombinesOutputsOfDifferentTypes() {
		Node<String, List<String>> flights = AgentNodes.builder("flights")
			.inputType(String.class)
			.outputType(new ParameterizedTypeReference<List<String>>() {
			})
			.action((city, ctx) -> List.of("AF123 to " + city))
			.build();
		Node<String, Integer> hotels = AgentNodes.builder("hotels")
			.inputType(String.class)
			.outputType(Integer.class)
			.action((city, ctx) -> city.length())
			.build();
		Node<String, Boolean> sunny = AgentNodes.builder("sunny")
			.inputType(String.class)
			.outputType(Boolean.class)
			.action((city, ctx) -> city.startsWith("P"))
			.build();
		Node<String, Plan> plan = AgentNodes.parallel("plan", List.<Node<String, ?>>of(flights, hotels, sunny),
				SelectionPolicy.<Object>all(),
				outputs -> new Plan(castList(outputs.get(0)), (Integer) outputs.get(1), (Boolean) outputs.get(2)),
				Plan.class);

		assertThat(plan.getOutputType().getType()).isEqualTo(Plan.class);
		assertThat(GraphAgent.builder(Graph.sequence(plan).build()).build().result("Paris").output())
			.isEqualTo(new Plan(List.of("AF123 to Paris"), 5, true));
	}

	@Test
	void parallelReturnsTheOutputsOfTheNodesSelectedByItsPolicyAndCancelsTheOtherOnes() {
		CountDownLatch started = new CountDownLatch(1);
		List<String> interrupted = new CopyOnWriteArrayList<>();
		Node<String, String> slow = sleeper("slow", started, interrupted);
		Node<String, String> second = AgentNodes.builder("second")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> {
				await(started);
				return "second " + input;
			})
			.build();
		Node<String, String> third = AgentNodes.builder("third")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> {
				await(started);
				return "third " + input;
			})
			.build();
		Node<String, List<String>> answers = AgentNodes.parallel("answers", List.of(slow, second, third),
				SelectionPolicy.first(2));

		assertThat(answers.getOutputType()).isEqualTo(new ParameterizedTypeReference<List<String>>() {
		});
		assertThat(GraphAgent.builder(Graph.sequence(answers).build()).build().result("question").output())
			.containsExactly("second question", "third question");
		assertThat(interrupted).containsExactly("slow");
	}

	@Test
	void parallelCombinesTheOutputsOfTheSelectedNodes() {
		List<Node<String, String>> voters = new ArrayList<>();
		for (String vote : List.of("yes", "no", "yes")) {
			voters.add(AgentNodes.builder("voter" + voters.size())
				.inputType(String.class)
				.outputType(String.class)
				.action((input, ctx) -> vote)
				.build());
		}
		Node<String, String> vote = AgentNodes.parallel("vote", voters, SelectionPolicy.all(),
				ExecutionContextPropagation.ISOLATED,
				votes -> (Collections.frequency(votes, "yes") * 2 > votes.size()) ? "yes" : "no",
				ParameterizedTypeReference.forType(String.class));

		assertThat(vote.getOutputType().getType()).isEqualTo(String.class);
		assertThat(GraphAgent.builder(Graph.sequence(vote).build()).build().result("deploy?").output())
			.isEqualTo("yes");
	}

	@Test
	void parallelCombinesOneOutputPerNodeWithNullForTheNodesNotSelected() {
		Node<String, String> a = AgentNodes.builder("a")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> "a")
			.build();
		Node<String, String> failing = AgentNodes.builder("failing")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> {
				throw new IllegalStateException("model outage");
			})
			.build();
		Node<String, String> c = AgentNodes.builder("c")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> "c")
			.build();
		Node<String, String> combined = AgentNodes.parallel("combined", List.of(a, failing, c),
				SelectionPolicy.atLeast(1), String::valueOf, String.class);
		Node<String, List<String>> selected = AgentNodes.parallel("selected", List.of(a, failing, c),
				SelectionPolicy.atLeast(1));

		assertThat(GraphAgent.builder(Graph.sequence(combined).build()).build().result("input").output())
			.isEqualTo("[a, null, c]");
		assertThat(GraphAgent.builder(Graph.sequence(selected).build()).build().result("input").output())
			.containsExactly("a", "c");
	}

	@Test
	void firstFailsOnceAllTheNodesFailed() {
		Node<String, String> failing = AgentNodes.builder("failing")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> {
				throw new IllegalStateException("model outage");
			})
			.build();
		Node<String, String> race = AgentNodes.parallel("race", List.of(failing), SelectionPolicy.first(),
				outputs -> outputs.get(0), String.class);

		assertThatExceptionOfType(RunException.class)
			.isThrownBy(() -> GraphAgent.builder(Graph.sequence(race).build()).build().result("question"))
			.havingCause()
			.withMessage("Parallel execution 'race' cannot be satisfied: 0 of the 1 branches succeeded, 1 required")
			.havingCause()
			.withMessage("model outage");
	}

	@Test
	void eachBranchCountsAgainstTheIterationBudget() {
		List<Node<String, String>> identities = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			identities.add(AgentNodes.builder("identity" + i)
				.inputType(String.class)
				.outputType(String.class)
				.action((input, ctx) -> input)
				.build());
		}
		Graph<String, List<String>> graph = Graph
			.sequence(AgentNodes.parallel("all", identities, SelectionPolicy.all()))
			.build();

		// The parallel node and its 10 branches
		assertThatExceptionOfType(RunException.class).isThrownBy(
				() -> GraphAgent.builder(graph).attribute(GraphWalker.MAX_ITERATIONS, ctx -> 10).build().result("item"))
			.havingRootCause()
			.withMessage("Graph exceeded max iteration: 10");
		assertThat(GraphAgent.builder(graph)
			.attribute(GraphWalker.MAX_ITERATIONS, ctx -> 11)
			.build()
			.result("item")
			.output()).isEqualTo(Collections.nCopies(10, "item"));
	}

	@Test
	void firstCancelsTheLoserAndTheStreamedRunWithListenersSucceeds() throws Exception {
		CountDownLatch slowStarted = new CountDownLatch(1);
		AtomicBoolean slowInterrupted = new AtomicBoolean();
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWhen("slow", () -> {
			slowStarted.countDown();
			try {
				this.release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				slowInterrupted.set(true);
				Thread.currentThread().interrupt();
			}
			return new AssistantMessage("slow answer");
		}).replyWhen("fast", () -> {
			await(slowStarted);
			return new AssistantMessage("fast answer from model B");
		});
		List<AgentEvent> listened = new CopyOnWriteArrayList<>();
		Node<String, String> fastest = AgentNodes.parallel("fastest",
				List.of(ask("modelA", "slow"), ask("modelB", "fast")), SelectionPolicy.first(),
				outputs -> outputs.stream().filter(Objects::nonNull).findFirst().orElseThrow(), String.class);
		Agent<String, String> agent = ModelGraphAgent.builder(Graph.sequence(fastest).build(), chatModel)
			.listener(AgentListener.of(AgentEvent.class, listened::add))
			.build();

		List<AgentEvent> streamed = new ArrayList<>();
		try (AgentRun<String> run = agent.run("question", RunIdentification.random(), true)) {
			Source<AgentEvent> events = run.events();
			while (events.receiveNext()) {
				streamed.add(events.next());
			}
		}

		assertThat(slowInterrupted).isTrue();
		for (List<AgentEvent> events : List.of(streamed, listened)) {
			assertThat(events).last()
				.isInstanceOfSatisfying(RunCompletedEvent.class,
						event -> assertThat(event.output()).isEqualTo("fast answer from model B"));
			// The cancelled loser publishes nothing more
			assertThat(events).noneMatch(NodeFailedEvent.class::isInstance);
			assertThat(events).filteredOn(NodeCompletedEvent.class::isInstance)
				.extracting(event -> ((NodeCompletedEvent) event).node())
				.containsExactly("modelB", "fastest");
			// Model frames of each branch, told apart by path
			assertThat(events).filteredOn(ModelEvent.ModelFrameEvent.class::isInstance)
				.extracting(AgentEvent::path)
				.containsOnly("fastest[modelB]/");
		}
		assertThat(streamed).containsExactlyElementsOf(listened);
	}

	@Test
	void failureCancelsTheSiblingsAndNoBranchEventFollowsTheFailureOfTheNode() {
		CountDownLatch slowStarted = new CountDownLatch(1);
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWhen("slow", () -> {
			slowStarted.countDown();
			try {
				this.release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			return new AssistantMessage("slow answer");
		}).replyWhen("failing", () -> {
			await(slowStarted);
			throw new IllegalStateException("model outage");
		});
		List<AgentEvent> events = new CopyOnWriteArrayList<>();
		Node<String, List<String>> both = AgentNodes.parallel("both",
				List.of(ask("slow", "slow"), ask("failing", "failing")), SelectionPolicy.all());
		Agent<String, List<String>> agent = ModelGraphAgent.builder(Graph.sequence(both).build(), chatModel)
			.listener(AgentListener.of(AgentEvent.class, events::add))
			.build();

		assertThatExceptionOfType(RunException.class).isThrownBy(() -> agent.result("question"))
			.havingRootCause()
			.withMessage("model outage");
		List<AgentEvent> afterNodeFailure = new ArrayList<>();
		boolean nodeFailed = false;
		for (AgentEvent event : events) {
			if (nodeFailed) {
				afterNodeFailure.add(event);
			}
			else if (event instanceof NodeFailedEvent failed && failed.node().equals("both")) {
				nodeFailed = true;
				assertThat(failed.error()).hasMessage("model outage");
			}
		}
		assertThat(nodeFailed).isTrue();
		assertThat(afterNodeFailure).extracting(AgentEvent::path).containsOnly("");
		assertThat(afterNodeFailure).last().isInstanceOf(RunFailedEvent.class);
		assertThat(events).filteredOn(NodeFailedEvent.class::isInstance)
			.extracting(event -> event.path() + ((NodeFailedEvent) event).node() + " "
					+ ((NodeFailedEvent) event).error().getClass().getSimpleName())
			.containsExactly("both[failing]/failing IllegalStateException", "both IllegalStateException");
	}

	@Test
	void closingTheRunInterruptsTheBranches() throws Exception {
		CountDownLatch started = new CountDownLatch(2);
		List<String> interrupted = new CopyOnWriteArrayList<>();
		Node<String, List<String>> both = AgentNodes.parallel("both",
				List.of(sleeper("a", started, interrupted), sleeper("b", started, interrupted)), SelectionPolicy.all());
		Agent<String, List<String>> agent = GraphAgent.builder(Graph.sequence(both).build()).build();

		try (AgentRun<List<String>> run = agent.run("go")) {
			Source<AgentEvent> events = run.events();
			assertThat(events.receiveNext()).isTrue();
			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

			assertTimeoutPreemptively(Duration.ofSeconds(5), run::close);
			assertThat(interrupted).containsExactlyInAnyOrder("a", "b");
		}
	}

	@Test
	void branchNodesGoThroughTheNodeInterceptors() {
		List<String> intercepted = new CopyOnWriteArrayList<>();
		NodeInterceptor interceptor = (jp, node, input, ctx) -> {
			intercepted.add(ctx.getPath() + node.getName());
			return jp.proceed(node, input, ctx);
		};
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWhen("security", "secure")
			.replyWhen("style", "clean");
		Node<String, List<String>> reviews = AgentNodes.parallel("reviews",
				List.of(ask("security", "security"), ask("style", "style")), SelectionPolicy.all());

		ModelGraphAgent.builder(Graph.sequence(reviews).build(), chatModel)
			.interceptor(interceptor)
			.build()
			.result("code");

		assertThat(intercepted).containsExactlyInAnyOrder("reviews", "reviews[security]/security",
				"reviews[style]/style");
	}

	@Test
	void parallelNodeRequiresTheContextsOfItsBranches() {
		Node<String, String> identity = AgentNodes.builder("identity")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, context) -> input)
			.build();
		Node<String, List<String>> reviews = AgentNodes.parallel("reviews",
				List.of(identity, ask("security", "security")), SelectionPolicy.all());

		assertThat(reviews.getContextType()).isEqualTo(ModelExecutionContext.class);
		assertThatIllegalStateException().isThrownBy(() -> GraphAgent.builder(Graph.sequence(reviews).build()).build())
			.withMessageContaining("[reviews]");
	}

	@Test
	void parallelBranchesAndSubgraphsPreserveCustomContextCapabilities() {
		CustomContext context = new CustomContext("custom: ");
		UserMessage initial = new UserMessage("initial");
		context.getConversation().appendMessages(context, List.of(initial));
		Node<String, String> branch = AgentNodes.builder("branch")
			.inputType(String.class)
			.outputType(String.class)
			.action(CustomContext.class, (input, ctx) -> {
				assertThat(ctx.getParent()).isSameAs(context);
				assertThat(ctx.getPipeline()).isSameAs(context.getPipeline());
				assertThat(ctx.getConversation()).isNotSameAs(context.getConversation());
				assertThat(ctx.getConversation().getMessages()).containsExactly(initial);
				ctx.getConversation().appendMessages(ctx, List.of(new UserMessage(input)));
				return ctx.prefix + input;
			})
			.build();
		Node<String, List<String>> parallel = AgentNodes.parallel("parallel", List.of(branch), SelectionPolicy.all());

		assertThat(new GraphWalker<>(Graph.sequence(parallel).build()).walk("test", context))
			.containsExactly("custom: test");
		assertThat(context.getConversation().getMessages()).containsExactly(initial);
		// The same override creates the contexts of subgraphs
		assertThat(context.nested("subgraph")).isInstanceOfSatisfying(CustomContext.class,
				subgraph -> assertThat(subgraph.getConversation()).isSameAs(context.getConversation()));
	}

	@Test
	void branchNamesAreValidated() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AgentNodes.parallel("reviews",
					List.of(ask("security", "security"), ask("security", "security")), SelectionPolicy.all()))
			.withMessageContaining("several nodes named 'security'");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AgentNodes.<String, String>parallel("none", List.of(), SelectionPolicy.all()))
			.withMessageContaining("at least one node");
	}

	private static Node<String, String> ask(String name, String question) {
		return AgentNodes.builder(name)
			.inputType(String.class)
			.outputType(String.class)
			.actionWithModel((input, ctx) -> ctx.call(new UserMessage(question + " " + input)).getText())
			.build();
	}

	private static Node<String, String> sleeper(String name, CountDownLatch started, List<String> interrupted) {
		return AgentNodes.builder(name).inputType(String.class).outputType(String.class).action((input, ctx) -> {
			started.countDown();
			try {
				Thread.sleep(60_000);
			}
			catch (InterruptedException ex) {
				interrupted.add(name);
				Thread.currentThread().interrupt();
			}
			return input;
		}).build();
	}

	private static Supplier<AssistantMessage> barrier(CountDownLatch barrier, String answer) {
		return () -> {
			barrier.countDown();
			assertThat(await(barrier)).as("model calls running at once").isTrue();
			return new AssistantMessage(answer);
		};
	}

	@SuppressWarnings("unchecked")
	private static List<String> castList(Object list) {
		return (List<String>) list;
	}

	private static boolean await(CountDownLatch latch) {
		try {
			return latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static final class CustomContext extends ExecutionContext {

		private final String prefix;

		CustomContext(String prefix) {
			super(RunIdentification.random(), ExecutionPipeline.builder().build(), false);
			this.prefix = prefix;
		}

		private CustomContext(CustomContext parent, String name, @Nullable ExecutionContextPropagation propagation) {
			super(parent, name, propagation);
			this.prefix = parent.prefix;
		}

		@Override
		protected CustomContext nested(String name, @Nullable ExecutionContextPropagation propagation) {
			return new CustomContext(this, name, propagation);
		}

	}

	record Plan(List<String> flights, int hotels, boolean sunny) {
	}

}
