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

import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Tests for the {@link RunHook run hooks} of the subagents of a graph.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class RunLifecycleGraphTests {

	private final List<String> log = new CopyOnWriteArrayList<>();

	@Test
	void subAgentWithRunHooksFailsTheRun() {
		Node<String, String> work = AgentNodes.builder("work")
			.inputType(String.class)
			.outputType(String.class)
			.action(value -> value)
			.build();
		Agent<String, String> inner = GraphAgent.builder(graph(work)).hook(new RecordingHook("inner")).build();
		Agent<String, String> outer = GraphAgent.builder(graph(AgentNodes.subAgent("inner", inner)))
			.hook(new RecordingHook("outer"))
			.build();

		Throwable thrown = catchThrowable(() -> outer.result("Hi"));

		assertThat(thrown).isInstanceOf(RunException.class)
			.cause()
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("Run hooks");
		// The subagent is rejected before its context is created, so no hook is invoked
		// for it
		assertThat(this.log).containsExactly("outer:onRunStart", "outer:onAgentStart", "outer:onAgentFailure",
				"outer:onRunFailure");
	}

	private static String nested(ExecutionContext context) {
		return (context.getParent() != null ? "@" + context.getPath() : "");
	}

	private static Graph<String, String> graph(Node<String, String> node) {
		return Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, node).edge(node, g.end));
	}

	/**
	 * A hook recording its invocations.
	 */
	private class RecordingHook implements RunHook, AgentLifecycleHook, TurnHook {

		private final String name;

		RecordingHook(String name) {
			this.name = name;
		}

		@Override
		public void onRunStart(ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onRunStart");
		}

		@Override
		public void onRunCompletion(Object output, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onRunCompletion:" + output);
		}

		@Override
		public void onRunFailure(RunException error, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onRunFailure");
		}

		@Override
		public void onRunInterruption(InteractionRequiredException interruption, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onRunInterruption");
		}

		@Override
		public void onAgentStart(ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onAgentStart" + nested(context));
		}

		@Override
		public void onAgentCompletion(Object output, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onAgentCompletion:" + output + nested(context));
		}

		@Override
		public void onAgentFailure(RuntimeException error, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onAgentFailure" + nested(context));
		}

		@Override
		public void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onAgentInterruption" + nested(context));
		}

		@Override
		public void onTurnProgress(String step, ExecutionContext context) {
			RunLifecycleGraphTests.this.log.add(this.name + ":onTurnProgress:" + step + "@" + context.getPath());
		}

	}

}
