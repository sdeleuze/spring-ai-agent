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

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.model.frame.ChatModelFrames;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.streamsource.SourceAdapter;

/**
 * A {@link ModelAccessor} delegating to a single {@link ChatModel}.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class SimpleModelAccessor implements ModelAccessor {

	private final ChatModel chatModel;

	/**
	 * Create an accessor delegating to the given chat model.
	 * @param chatModel the chat model performing the calls and providing the default
	 * options
	 */
	public SimpleModelAccessor(ChatModel chatModel) {
		this.chatModel = chatModel;
	}

	@Override
	public ChatResponse call(Prompt prompt, ExecutionContext context) {
		return this.chatModel.call(prompt);
	}

	@Override
	public Source<ChatModelFrame> stream(Prompt prompt, ExecutionContext context) {
		return SourceAdapter.toSource(ChatModelFrames.from(this.chatModel.stream(prompt)));
	}

	@Override
	public ChatOptions getDefaultOptions() {
		return this.chatModel.getOptions();
	}

}
