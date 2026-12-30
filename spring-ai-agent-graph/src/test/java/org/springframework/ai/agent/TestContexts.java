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

/**
 * {@link ExecutionContext}s without features, for tests.
 *
 * @author Sebastien Deleuze
 */
public final class TestContexts {

	/**
	 * A pipeline without hooks, listeners and interceptors, publishable without being
	 * bound to a run.
	 */
	public static final ExecutionPipeline EMPTY_PIPELINE = ExecutionPipeline.builder().build();

	private TestContexts() {
	}

	/**
	 * A root context with a random run identification and the {@link #EMPTY_PIPELINE}.
	 */
	public static ExecutionContext root() {
		return root(RunIdentification.random());
	}

	/**
	 * A root context with the given run identification and the {@link #EMPTY_PIPELINE}.
	 */
	public static ExecutionContext root(RunIdentification runId) {
		return ExecutionContext.root(runId, EMPTY_PIPELINE);
	}

	/**
	 * The context of a subagent without features, nested in the given one.
	 */
	public static ExecutionContext nested(ExecutionContext parent, String name,
			ExecutionContextPropagation propagation) {
		return ExecutionContext.nested(parent, EMPTY_PIPELINE, name, propagation);
	}

}
