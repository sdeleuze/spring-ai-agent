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

package org.springframework.ai.agent.test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * A {@link ChatModel} test double that replies with scripted messages and records the
 * prompts it receives. When {@link #stream(Prompt) streaming}, the text of each reply is
 * split into one chunk per word, the tool calls coming with the last chunk.
 * <p>
 * Thread-safe: concurrent calls, in no deterministic order, are best answered with
 * {@link #replyWhen(String, Supplier) routed replies}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public class ScriptedChatModel implements ChatModel {

	private final Deque<Supplier<AssistantMessage>> replies = new ArrayDeque<>();

	private final List<RoutedReply> routedReplies = new ArrayList<>();

	private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

	private volatile @Nullable Usage usage;

	/**
	 * Reply to the corresponding call with an assistant message with the given text.
	 * @param text the text of the reply
	 * @return this model, for chaining
	 */
	public ScriptedChatModel reply(String text) {
		return reply(AssistantMessage.builder().part(TextPart.of(text)).build());
	}

	/**
	 * Reply to the corresponding call with the given assistant message.
	 * @param reply the reply
	 * @return this model, for chaining
	 */
	public synchronized ScriptedChatModel reply(AssistantMessage reply) {
		this.replies.add(() -> reply);
		return this;
	}

	/**
	 * Reply to the corresponding call with a request to call the given tool.
	 * @param toolName the name of the tool to call
	 * @param arguments the JSON arguments of the tool call
	 * @return this model, for chaining
	 */
	public synchronized ScriptedChatModel replyWithToolCall(String toolName, String arguments) {
		ToolCall toolCall = new ToolCall("call-" + (this.replies.size() + 1), "function", toolName, arguments);
		AssistantMessage reply = AssistantMessage.builder()
			.part(TextPart.of(""))
			.properties(Map.of())
			.toolCalls(List.of(toolCall))
			.build();
		this.replies.add(() -> reply);
		return this;
	}

	/**
	 * Reply with the given text to the first call whose prompt contains
	 * {@code promptContaining}, the other calls getting the replies of
	 * {@link #reply(String)} in order.
	 * @param promptContaining the text the prompt of the call contains
	 * @param text the text of the reply
	 * @return this model, for chaining
	 */
	public ScriptedChatModel replyWhen(String promptContaining, String text) {
		AssistantMessage reply = AssistantMessage.builder().part(TextPart.of(text)).build();
		return replyWhen(promptContaining, () -> reply);
	}

	/**
	 * Variant of {@link #replyWhen(String, String)} with a reply computed on call, which
	 * may block or throw.
	 * @param promptContaining the text the prompt of the call contains
	 * @param reply the supplier of the reply
	 * @return this model, for chaining
	 */
	public synchronized ScriptedChatModel replyWhen(String promptContaining, Supplier<AssistantMessage> reply) {
		this.routedReplies.add(new RoutedReply(promptContaining, reply));
		return this;
	}

	/**
	 * Report the given usage with each response, with the last chunk when streaming.
	 * @param promptTokens the number of prompt tokens
	 * @param completionTokens the number of completion tokens
	 * @return this model, for chaining
	 */
	public ScriptedChatModel usage(int promptTokens, int completionTokens) {
		this.usage = new DefaultUsage(promptTokens, completionTokens);
		return this;
	}

	/**
	 * Fail the corresponding call, simulating a model outage or a crash.
	 * @param message the message of the {@link IllegalStateException} thrown
	 * @return this model, for chaining
	 */
	public synchronized ScriptedChatModel failure(String message) {
		this.replies.add(() -> {
			throw new IllegalStateException(message);
		});
		return this;
	}

	@Override
	public ChatResponse call(Prompt prompt) {
		return response(nextReply(prompt), true);
	}

	private AssistantMessage nextReply(Prompt prompt) {
		this.prompts.add(prompt);
		Supplier<AssistantMessage> reply = pollReply(prompt);
		if (reply == null) {
			throw new IllegalStateException("No more scripted replies, received " + prompt);
		}
		// Outside of the lock, since the reply may block
		return reply.get();
	}

	private synchronized @Nullable Supplier<AssistantMessage> pollReply(Prompt prompt) {
		for (Iterator<RoutedReply> iterator = this.routedReplies.iterator(); iterator.hasNext();) {
			RoutedReply routed = iterator.next();
			if (prompt.getContents().contains(routed.promptContaining())) {
				iterator.remove();
				return routed.reply();
			}
		}
		return this.replies.poll();
	}

	private ChatResponse response(AssistantMessage message, boolean withUsage) {
		Usage usage = this.usage;
		if (usage == null || !withUsage) {
			return new ChatResponse(List.of(new Generation(message)));
		}
		return new ChatResponse(List.of(new Generation(message)), ChatResponseMetadata.builder().usage(usage).build());
	}

	@Override
	public Flux<ChatResponse> stream(Prompt prompt) {
		return Flux.defer(() -> Flux.fromIterable(chunks(nextReply(prompt))));
	}

	private List<ChatResponse> chunks(AssistantMessage reply) {
		String text = (reply.getText() != null ? reply.getText() : "");
		List<String> words = new ArrayList<>();
		int start = 0;
		for (int i = 1; i < text.length(); i++) {
			if (text.charAt(i) == ' ') {
				words.add(text.substring(start, i));
				start = i;
			}
		}
		words.add(text.substring(start));
		List<ChatResponse> chunks = new ArrayList<>();
		for (int i = 0; i < words.size(); i++) {
			boolean last = (i == words.size() - 1);
			AssistantMessage chunk = AssistantMessage.builder()
				.part(TextPart.of(words.get(i)))
				.properties(Map.of())
				.toolCalls(last ? reply.getToolCalls() : List.of())
				.build();
			chunks.add(response(chunk, last));
		}
		return chunks;
	}

	@Override
	public ChatOptions getOptions() {
		return ToolCallingChatOptions.builder().build();
	}

	/**
	 * Return the prompts received so far, in order.
	 * @return the received prompts
	 */
	public List<Prompt> getPrompts() {
		return this.prompts;
	}

	/**
	 * Return the last prompt received.
	 * @return the last received prompt
	 */
	public Prompt lastPrompt() {
		return this.prompts.get(this.prompts.size() - 1);
	}

	private record RoutedReply(String promptContaining, Supplier<AssistantMessage> reply) {
	}

}
