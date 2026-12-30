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

import java.util.List;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import org.jspecify.annotations.Nullable;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.util.Assert;

/**
 * A container for a structured response holding it both in raw form and parsed. The
 * parsed value is {@code null} if and only if the message has tool calls.
 *
 * @param <T> the type of structured data held
 */
// Serialized from its fields, since value() rejects the absent value of a response with
// tool calls
@JsonAutoDetect(fieldVisibility = Visibility.ANY, getterVisibility = Visibility.NONE,
		isGetterVisibility = Visibility.NONE)
public record StructuredResponse<T>(AssistantMessage message, @Nullable T value) {

	public StructuredResponse {
		Assert.isTrue(value == null ^ !message.hasToolCalls(),
				"null value is only acceptable if tool calls are present");
	}

	/**
	 * Return whether the message has tool calls, in which case it has no value.
	 */
	public boolean hasToolCalls() {
		return this.message.hasToolCalls();
	}

	/**
	 * Return the tool calls of the message.
	 */
	public List<ToolCall> getToolCalls() {
		return this.message.getToolCalls();
	}

	/**
	 * Create a response with the given message, which has tool calls, and no value.
	 */
	public StructuredResponse(AssistantMessage message) {
		this(message, null);
	}

	/**
	 * Return the parsed value.
	 * @throws IllegalArgumentException if the message has tool calls, so no value
	 */
	public T value() {
		Assert.notNull(this.value, "value is assumed to be non-null");
		return this.value;
	}
}
