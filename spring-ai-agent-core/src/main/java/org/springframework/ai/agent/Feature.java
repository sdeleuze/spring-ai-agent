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
 * Extension that installs hooks, listeners, and interceptors on an agent.
 *
 * <p>
 * {@link AgentHook Hooks} participate at execution boundaries, {@link AgentInterceptor
 * interceptors} wrap operations, and {@link AgentListener listeners} observe events
 * asynchronously.
 *
 * <p>
 * Implementations may install themselves or separate callback instances through
 * {@link #install(ExecutionPipeline.Builder)}. For a single callback, use the
 * {@link AbstractAgentBuilder#hook(AgentHook) hook},
 * {@link AbstractAgentBuilder#listener(AgentListener) listener}, or
 * {@link AbstractAgentBuilder#interceptor(AgentInterceptor) interceptor} builder method.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @see AbstractAgentBuilder#enable(Feature)
 */
@FunctionalInterface
public interface Feature {

	/**
	 * Install the hooks, listeners and interceptors of this feature with the given
	 * builder.
	 * @param pipeline the builder for the pipeline of the agent
	 */
	void install(ExecutionPipeline.Builder pipeline);

}
