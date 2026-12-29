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

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.model.ModelAccessor;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallCompletedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallFailedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.resolution.StaticToolCallbackResolver;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.ai.tool.support.ToolUtils;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * The tools of an agent, executing the tool calls requested by its model, whether the
 * tool loop is owned by the agent or by a {@code ChatClient}.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class ToolsContext {

	private final ToolCallbackResolver toolCallbackResolver;

	private final List<ToolCallback> toolCallbacks;

	/**
	 * Create a context with the given tools, resolved by name.
	 * @param toolCallbacks the tools, copied
	 * @throws IllegalStateException if several tools have the same name
	 */
	public ToolsContext(List<ToolCallback> toolCallbacks) {
		Assert.noNullElements(toolCallbacks, "toolCallbacks must not contain null elements");
		List<String> duplicateToolNames = ToolUtils.getDuplicateToolNames(toolCallbacks);
		Assert.state(duplicateToolNames.isEmpty(),
				() -> "Multiple tools with the same name (" + String.join(", ", duplicateToolNames)
						+ "), check the tools of the agent and of the model default options");
		this.toolCallbacks = List.copyOf(toolCallbacks);
		this.toolCallbackResolver = new StaticToolCallbackResolver(this.toolCallbacks);
	}

	/**
	 * Create a context with the tools of the default options of the given model accessor,
	 * if any, followed by the given tools, resolved by name. The tools of the default
	 * options are read once, when creating this context.
	 * @param modelAccessor the accessor providing the default options of the model
	 * @param toolCallbacks the tools, copied
	 * @throws IllegalStateException if several tools have the same name
	 * @see ModelAccessor#getDefaultOptions()
	 */
	public ToolsContext(ModelAccessor modelAccessor, List<ToolCallback> toolCallbacks) {
		this(withDefaultToolCallbacks(modelAccessor.getDefaultOptions(), toolCallbacks));
	}

	private static List<ToolCallback> withDefaultToolCallbacks(ChatOptions defaultOptions,
			List<ToolCallback> toolCallbacks) {
		if (!(defaultOptions instanceof ToolCallingChatOptions options)
				|| CollectionUtils.isEmpty(options.getToolCallbacks())) {
			return toolCallbacks;
		}
		List<ToolCallback> merged = new ArrayList<>(options.getToolCallbacks());
		merged.addAll(toolCallbacks);
		return merged;
	}

	/**
	 * Execute a call of one of these tools through the {@link ToolCallInterceptor}s of
	 * the run, publishing its {@link ToolEvent events}. The tool is resolved with the
	 * name the interceptors proceed with, and gets the attributes of {@code context} if
	 * it is an {@link AttributeAwareToolCallback}.
	 * <p>
	 * Any exception is published as a {@link ToolCallFailedEvent}, then thrown as is,
	 * including a {@link ToolExecutionException}, thrown by a tool like a {@code @Tool}
	 * method failing: turning it into a result sent to the model is up to the tool loop.
	 * <p>
	 * An {@link InteractionRequiredException} wrapped in a {@link ToolExecutionException}
	 * by such a tool is unwrapped before reaching the interceptors, so that it interrupts
	 * the run instead of being sent to the model.
	 * @param id the identifier of the tool call requested by the model, if known, only
	 * given to the events, a blank one being considered as unknown
	 * @param name the name of the tool, as sent by the model
	 * @param arguments the arguments of the call, as sent by the model
	 * @param toolContext the tool context given to the tool, if any
	 * @param context the context of the agent calling the tool
	 * @return the result of the call, as returned by the interceptors
	 * @throws IllegalStateException if no tool has the name the interceptors proceed with
	 * @throws InteractionRequiredException if the tool or an interceptor interrupts the
	 * run
	 */
	public String executeToolCall(@Nullable String id, String name, String arguments, @Nullable ToolContext toolContext,
			ExecutionContext context) {
		String path = context.getPath();
		// Some model providers supply no id, which Spring AI can turn into an empty one
		@Nullable String eventId = StringUtils.hasText(id) ? id : null;
		context.getPipeline().publish(new ToolCallStartedEvent(path, eventId, name, arguments));
		String result;
		try {
			result = context.getPipeline()
				.intercept(ToolCallInterceptor.class,
						(toolName, toolInput, ctx) -> call(toolName, toolInput, toolContext, ctx))
				.proceed(name, arguments, context);
		}
		catch (RuntimeException ex) {
			context.getPipeline().publish(new ToolCallFailedEvent(path, eventId, name, arguments, ex));
			throw ex;
		}
		context.getPipeline().publish(new ToolCallCompletedEvent(path, eventId, name, arguments, result));
		return result;
	}

	private String call(String name, String arguments, @Nullable ToolContext toolContext, ExecutionContext context) {
		ToolCallback tcb = this.toolCallbackResolver.resolve(name);
		if (tcb == null) {
			throw new IllegalStateException("Tool Callback could not be resolved: " + name);
		}
		try {
			return (tcb instanceof AttributeAwareToolCallback callback
					? callback.call(arguments, toolContext, new ContextAttributes(context))
					: tcb.call(arguments, toolContext));
		}
		catch (ToolExecutionException ex) {
			// @Tool methods and functions wrap what they throw, but an interruption is
			// not a failure the model can recover from
			if (ex.getCause() instanceof InteractionRequiredException interruption) {
				throw interruption;
			}
			throw ex;
		}
	}

	/**
	 * Return the tools, as an immutable list.
	 */
	public List<ToolCallback> getToolCallbacks() {
		return this.toolCallbacks;
	}

}
