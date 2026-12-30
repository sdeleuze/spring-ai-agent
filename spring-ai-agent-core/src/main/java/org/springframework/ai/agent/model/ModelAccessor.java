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

import io.spring.streamsource.Source;
import reactor.core.publisher.Flux;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.model.frame.ChatModelFrames;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.streamsource.SourceAdapter;

/**
 * Strategy performing the model calls of a {@link ModelExecutionContext}.
 * <p>
 * Implementations can wrap a {@link ChatModel} (see {@link SimpleModelAccessor}), or
 * switch models per call, for example based on the
 * {@link ExecutionContext#getAttribute(AttributeKey) attributes} of the context of the
 * call.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public interface ModelAccessor {

	// ImageModel getImageModel()

	/**
	 * Call the model with the given prompt and return its whole response.
	 * @param prompt the prompt sent to the model
	 * @param context the context of the agent calling the model
	 */
	ChatResponse call(Prompt prompt, ExecutionContext context);

	/**
	 * Streaming variant of {@link #call(Prompt, ExecutionContext)}, used with model
	 * streaming, the default of {@link Agent#run(Object) asynchronous agent runs}.
	 * Unsupported by default; callers can disable model streaming with
	 * {@link Agent#run(Object, org.springframework.ai.agent.RunIdentification, boolean)}.
	 * <p>
	 * Return frames in the order defined by {@link ChatModelFrame}. The caller closes the
	 * source after consumption. Use {@link ChatModelFrames#from(Flux)} and
	 * {@link SourceAdapter#toSource(org.reactivestreams.Publisher)} to adapt a streamed
	 * {@link ChatModel} response.
	 * @param prompt the prompt sent to the model
	 * @param context the context of the agent calling the model
	 * @throws UnsupportedOperationException if this accessor does not support streaming
	 */
	default Source<ChatModelFrame> stream(Prompt prompt, ExecutionContext context) {
		throw new UnsupportedOperationException(getClass().getName() + " does not support streaming");
	}

	/**
	 * Return the default model options, sent with each model call of the agent. Their
	 * tools, if any, are available along with the agent's tools, see
	 * {@link org.springframework.ai.agent.tools.ToolsContext#ToolsContext(ModelAccessor, java.util.List)}.
	 * <p>
	 * Return empty options by default.
	 */
	default ChatOptions getDefaultOptions() {
		return ToolCallingChatOptions.builder().build();
	}

}
