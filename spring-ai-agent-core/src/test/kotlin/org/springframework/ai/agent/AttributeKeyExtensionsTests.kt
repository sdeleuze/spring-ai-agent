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
import org.junit.jupiter.api.Test

/**
 * Tests for [AttributeKey] Kotlin extensions.
 *
 * @author Sebastien Deleuze
 */
class AttributeKeyExtensionsTests {

	@Test
	fun `attributeKey with a class type`() {
		val key = attributeKey<String>("greeting")

		assertThat(key).isEqualTo(AttributeKey.of("greeting", String::class.java))
	}

	@Test
	fun `attributeKey with a primitive type`() {
		val key = attributeKey<Int>("count")
		val ctx = ExecutionContext.root(RunIdentification("123", "456"), TestContexts.EMPTY_PIPELINE)
		ctx.setAttribute(key, 42)

		assertThat(key.type()).isEqualTo(Integer::class.java)
		assertThat(ctx.getAttribute(key)).isEqualTo(42)
	}

	@Test
	fun `attributeKey with a generic type`() {
		val key = attributeKey<List<String>>("names")
		val ctx = ExecutionContext.root(RunIdentification("123", "456"), TestContexts.EMPTY_PIPELINE)
		ctx.setAttribute(key, listOf("a", "b"))

		assertThat(key.type()).isEqualTo(List::class.java)
		assertThat(ctx.getAttribute(key)).containsExactly("a", "b")
	}

}
