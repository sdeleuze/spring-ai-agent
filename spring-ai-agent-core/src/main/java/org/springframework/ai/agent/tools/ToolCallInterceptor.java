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

package org.springframework.ai.agent.tools;

import org.springframework.ai.agent.AgentInterceptor;
import org.springframework.ai.agent.ExecutionContext;

/**
 * An {@link AgentInterceptor} wrapping the tool calls of the agents of a run, for
 * instance to replay a recorded result, ask for an approval, or turn an exception into a
 * result.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
@FunctionalInterface
public interface ToolCallInterceptor extends AgentInterceptor<ToolCallInterceptor.Joinpoint> {

	/**
	 * Intercept a tool call.
	 * @param jp the rest of the chain, ending with the call of the tool
	 * @param name the name of the tool
	 * @param arguments the arguments of the call, as sent by the model
	 * @param context the context of the agent calling the tool
	 * @return the result sent back to the model
	 */
	String aroundToolCall(Joinpoint jp, String name, String arguments, ExecutionContext context);

	@Override
	default Joinpoint wrap(Joinpoint next) {
		return (name, arguments, context) -> aroundToolCall(next, name, arguments, context);
	}

	/**
	 * The rest of the chain of a tool call.
	 */
	@FunctionalInterface
	interface Joinpoint {

		String proceed(String name, String arguments, ExecutionContext context);

	}

}
