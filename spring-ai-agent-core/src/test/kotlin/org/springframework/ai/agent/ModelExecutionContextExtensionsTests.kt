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
package org.springframework.ai.agent

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.springframework.ai.agent.model.SimpleModelAccessor
import org.springframework.ai.agent.test.ScriptedChatModel
import org.springframework.ai.chat.messages.UserMessage

/**
 * Tests for [ModelExecutionContext] Kotlin extensions.
 *
 * @author Sebastien Deleuze
 */
class ModelExecutionContextExtensionsTests {

	@Test
	fun `callStructured with a simple type`() {
		val ctx = context(ScriptedChatModel().reply("42"))

		assertThat(ctx.callStructured<Int>(UserMessage("The answer?")).value()).isEqualTo(42)
	}

	@Test
	fun `callStructured with a generic type`() {
		val ctx = context(ScriptedChatModel().reply("""["Paris","Lyon"]"""))

		val response = ctx.callStructured<List<String>>(UserMessage("Two French cities?"))

		assertThat(response.hasToolCalls()).isFalse()
		assertThat(response.value()).containsExactly("Paris", "Lyon")
	}

	@Test
	fun `callStructured with tool calls`() {
		val ctx = context(ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}"""))

		val response = ctx.callStructured<List<String>>(UserMessage("Weather in Paris?"))

		assertThat(response.hasToolCalls()).isTrue()
		assertThat(response.toolCalls).hasSize(1)
		assertThatIllegalArgumentException().isThrownBy { response.value() }
	}

	private fun context(chatModel: ScriptedChatModel) = ModelExecutionContext.root(RunIdentification("123", "456"),
		TestContexts.EMPTY_PIPELINE, SimpleModelAccessor(chatModel), emptyList())

}
