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

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.TestContexts;
import org.springframework.ai.agent.model.ModelAccessor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.function.FunctionToolCallback;
import org.springframework.ai.tool.metadata.ToolMetadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Tests for {@link ToolsContext}.
 *
 * @author Sebastien Deleuze
 */
class ToolsContextTests {

	private final ToolCallback search = tool("search");

	private final ToolCallback readFile = tool("readFile");

	@Test
	void toolsWithTheSameNameAreRejected() {
		assertThatIllegalStateException().isThrownBy(() -> new ToolsContext(List.of(this.search, tool("search"))))
			.withMessageContaining("Multiple tools with the same name (search)");
	}

	@Test
	void toolsWithReturnDirectAreRejected() {
		ToolCallback returnDirect = FunctionToolCallback.builder("lookup", (String input) -> input)
			.description("A tool")
			.inputType(String.class)
			.toolMetadata(ToolMetadata.builder().returnDirect(true).build())
			.build();

		assertThatIllegalStateException().isThrownBy(() -> new ToolsContext(List.of(this.search, returnDirect)))
			.withMessage("Tools configured as returnDirect=true are not supported: lookup");
	}

	@Test
	void toolsOfTheModelDefaultOptionsComeFirst() {
		ModelAccessor accessor = accessor(ToolCallingChatOptions.builder().toolCallbacks(this.search).build());
		ToolsContext toolsContext = new ToolsContext(accessor, List.of(this.readFile));

		assertThat(toolsContext.getToolCallbacks()).containsExactly(this.search, this.readFile);
	}

	@Test
	void modelDefaultOptionsWithoutTools() {
		ToolsContext toolsContext = new ToolsContext(accessor(ChatOptions.builder().build()), List.of(this.readFile));

		assertThat(toolsContext.getToolCallbacks()).containsExactly(this.readFile);
	}

	@Test
	void sameToolInTheModelDefaultOptionsAndTheAgentIsRejected() {
		ModelAccessor accessor = accessor(ToolCallingChatOptions.builder().toolCallbacks(this.search).build());

		assertThatIllegalStateException().isThrownBy(() -> new ToolsContext(accessor, List.of(this.search)))
			.withMessageContaining("Multiple tools with the same name (search)");
	}

	@Test
	void toolIsExecutedWithTheToolContext() {
		ToolCallback tool = FunctionToolCallback
			.builder("search", (String input, ToolContext toolContext) -> input + toolContext.getContext().get("user"))
			.description("A tool")
			.inputType(String.class)
			.build();
		ToolsContext toolsContext = new ToolsContext(List.of(tool, this.readFile));

		String result = toolsContext.executeToolCall("call-1", "search", "\"query of \"",
				new ToolContext(Map.of("user", "alice")), TestContexts.root());

		assertThat(result).isEqualTo("\"query of alice\"");
	}

	@Test
	void toolExecutionExceptionIsThrown() {
		ToolCallback tool = FunctionToolCallback.builder("search", (String input) -> {
			throw new IllegalArgumentException("Invalid query");
		}).description("A tool").inputType(String.class).build();
		ToolsContext toolsContext = new ToolsContext(List.of(tool));

		assertThatExceptionOfType(ToolExecutionException.class)
			.isThrownBy(() -> toolsContext.executeToolCall("call-1", "search", "\"query\"", null, TestContexts.root()))
			.withMessage("Invalid query");
	}

	@Test
	void unknownToolIsRejected() {
		ToolsContext toolsContext = new ToolsContext(List.of(this.search));

		assertThatIllegalStateException()
			.isThrownBy(
					() -> toolsContext.executeToolCall("call-1", "readFile", "\"query\"", null, TestContexts.root()))
			.withMessageContaining("readFile");
	}

	private static ToolCallback tool(String name) {
		return FunctionToolCallback.builder(name, (String input) -> input)
			.description("A tool")
			.inputType(String.class)
			.build();
	}

	private static ModelAccessor accessor(ChatOptions defaultOptions) {
		return new ModelAccessor() {

			@Override
			public ChatResponse call(Prompt prompt, ExecutionContext context) {
				throw new UnsupportedOperationException();
			}

			@Override
			public ChatOptions getDefaultOptions() {
				return defaultOptions;
			}

		};
	}

}
