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

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.AgentLifecycleEvent.AgentCompletedEvent;
import org.springframework.ai.agent.AgentLifecycleEvent.AgentStartedEvent;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunStartedEvent;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for the {@link AgentLifecycleHook agent lifecycle hooks} and
 * {@link AgentLifecycleEvent events} of subagents run by a graph.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class AgentLifecycleGraphTests {

	private final List<String> log = new CopyOnWriteArrayList<>();

	@Test
	void hooksOfTheParentAgentsAreInvokedBeforeTheOnesOfTheNestedAgent() {
		Agent<String, String> inner = GraphAgent.builder(graph(echo("work"))).hook(new RecordingHook("inner")).build();
		Agent<String, String> outer = GraphAgent.builder(graph(AgentNodes.subAgent("inner", inner)))
			.hook(new RecordingHook("outer"))
			.build();

		assertThat(outer.result("Hi").output()).isEqualTo("Hi");
		assertThat(this.log).containsExactly("outer:onAgentStart@", "outer:onAgentStart@inner/",
				"inner:onAgentStart@inner/", "outer:onAgentCompletion:Hi@inner/", "inner:onAgentCompletion:Hi@inner/",
				"outer:onAgentCompletion:Hi@");
	}

	@Test
	void nestedAgentPublishesItsLifecycleEventsWithItsPathButNoRunEvents() {
		List<AgentEvent> outerEvents = new CopyOnWriteArrayList<>();
		List<AgentEvent> innerEvents = new CopyOnWriteArrayList<>();
		Agent<String, String> inner = GraphAgent.builder(graph(echo("work")))
			.listener(AgentListener.of(AgentEvent.class, innerEvents::add))
			.build();
		Agent<String, String> outer = GraphAgent.builder(graph(AgentNodes.subAgent("inner", inner)))
			.listener(AgentListener.of(AgentEvent.class, outerEvents::add))
			.build();

		assertThat(outer.result("Hi").output()).isEqualTo("Hi");
		assertThat(outerEvents).filteredOn(event -> event instanceof RunEvent || event instanceof AgentLifecycleEvent)
			.map(AgentLifecycleGraphTests::describe)
			.containsExactly("RunStartedEvent@", "AgentStartedEvent@", "AgentStartedEvent@inner/",
					"AgentCompletedEvent@inner/", "AgentCompletedEvent@", "RunCompletedEvent@");
		assertThat(innerEvents).filteredOn(event -> event instanceof RunEvent || event instanceof AgentLifecycleEvent)
			.map(AgentLifecycleGraphTests::describe)
			.containsExactly("AgentStartedEvent@inner/", "AgentCompletedEvent@inner/");
		assertThat(innerEvents).filteredOn(AgentLifecycleEvent.class::isInstance)
			.allSatisfy(event -> assertThat(((AgentLifecycleEvent) event).path()).isNotEmpty())
			.contains(new AgentStartedEvent("inner/", "Hi"), new AgentCompletedEvent("inner/", "Hi"));
		assertThat(outerEvents).filteredOn(AgentStartedEvent.class::isInstance)
			.first()
			.satisfies(event -> assertThat(((AgentStartedEvent) event).path()).isEmpty());
		assertThat(outerEvents).first().isInstanceOf(RunStartedEvent.class);
		assertThat(outerEvents).last().isInstanceOf(RunCompletedEvent.class);
	}

	@Test
	void hookCanOnlyHandleSubAgents() {
		Agent<String, String> inner = GraphAgent.builder(graph(echo("work"))).build();
		Graph<String, String> part = graph(AgentNodes.subAgent("inner", inner));
		AgentLifecycleHook subAgentsOnly = new AgentLifecycleHook() {

			@Override
			public void onAgentStart(ExecutionContext context) {
				if (context.getParent() != null) {
					AgentLifecycleGraphTests.this.log.add("subagent:" + context.getPath());
				}
			}

		};
		Agent<String, String> outer = GraphAgent.builder(graph(AgentNodes.subgraph("part", part)))
			.hook(subAgentsOnly)
			.build();

		assertThat(outer.result("Hi").output()).isEqualTo("Hi");
		// The subgraph is part of the outer agent, not a subagent
		assertThat(this.log).containsExactly("subagent:part/inner/");
	}

	private static Graph<String, String> graph(Node<String, String> node) {
		return Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, node).edge(node, g.end));
	}

	private static Node<String, String> echo(String name) {
		return AgentNodes.builder(name).inputType(String.class).outputType(String.class).action(value -> value).build();
	}

	private static String describe(AgentEvent event) {
		return event.getClass().getSimpleName() + "@" + event.path();
	}

	/**
	 * A hook recording its invocations.
	 */
	private class RecordingHook implements AgentLifecycleHook {

		private final String name;

		RecordingHook(String name) {
			this.name = name;
		}

		@Override
		public void onAgentStart(ExecutionContext context) {
			AgentLifecycleGraphTests.this.log.add(this.name + ":onAgentStart@" + context.getPath());
		}

		@Override
		public void onAgentCompletion(Object output, ExecutionContext context) {
			AgentLifecycleGraphTests.this.log.add(this.name + ":onAgentCompletion:" + output + "@" + context.getPath());
		}

		@Override
		public void onAgentFailure(RuntimeException error, ExecutionContext context) {
			AgentLifecycleGraphTests.this.log.add(this.name + ":onAgentFailure@" + context.getPath());
		}

		@Override
		public void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
			AgentLifecycleGraphTests.this.log.add(this.name + ":onAgentInterruption@" + context.getPath());
		}

	}

}
