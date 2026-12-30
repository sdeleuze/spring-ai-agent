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
import org.springframework.ai.agent.ExecutionContext;

/**
 * The attributes of an {@link ExecutionContext}, given to
 * {@link AttributeAwareToolCallback}s, the context remaining available to
 * {@link AgentTools} only.
 *
 * @author Sebastien Deleuze
 */
record ContextAttributes(ExecutionContext context) implements AttributeAccessor {

	@Override
	public <T> @Nullable T getAttribute(AttributeKey<T> key) {
		return this.context.getAttribute(key);
	}

}
