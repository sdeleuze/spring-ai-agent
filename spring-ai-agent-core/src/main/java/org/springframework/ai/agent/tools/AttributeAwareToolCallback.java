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

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AttributeAccessor;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;

/**
 * A {@link ToolCallback} given access to the attributes of the calling agent, which are
 * not part of the {@link ToolContext}.
 *
 * @author Sebastien Deleuze
 */
public interface AttributeAwareToolCallback extends ToolCallback {

	@Override
	default String call(String input) {
		return call(input, null);
	}

	@Override
	default String call(String input, @Nullable ToolContext toolContext) {
		return call(input, toolContext, new AttributeAccessor() {

			@Override
			public <T> @Nullable T getAttribute(AttributeKey<T> key) {
				return null;
			}

		});
	}

	/**
	 * Execute the tool with the given attributes.
	 * @param input the tool input
	 * @param toolContext the tool context, if any
	 * @param attributes the attributes of the calling agent, after the
	 * {@link ToolCallInterceptor}s, none if not called by an agent
	 * @return the tool result
	 */
	String call(String input, @Nullable ToolContext toolContext, AttributeAccessor attributes);

}
