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

package org.springframework.ai.agent.model;

import org.springframework.ai.agent.AgentInterceptor;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * An {@link AgentInterceptor} wrapping the model calls of the agents of a run, for
 * instance to rewrite the prompt, retry, switch to a fallback model, or return a recorded
 * response without proceeding.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
@FunctionalInterface
public interface ModelCallInterceptor extends AgentInterceptor<ModelCallInterceptor.Joinpoint> {

	/**
	 * Intercept a model call.
	 * @param jp the rest of the chain, ending with the call of the model
	 * @param prompt the prompt sent to the model
	 * @param context the context of the agent calling the model
	 * @return the response of the model
	 */
	ChatResponse aroundModelCall(Joinpoint jp, Prompt prompt, ExecutionContext context);

	@Override
	default Joinpoint wrap(Joinpoint next) {
		return (prompt, context) -> aroundModelCall(next, prompt, context);
	}

	/**
	 * The rest of the chain of a model call.
	 */
	@FunctionalInterface
	interface Joinpoint {

		ChatResponse proceed(Prompt prompt, ExecutionContext context);

	}

}
