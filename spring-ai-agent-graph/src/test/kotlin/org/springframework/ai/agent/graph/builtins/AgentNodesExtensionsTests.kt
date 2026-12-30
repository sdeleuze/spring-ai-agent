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

package org.springframework.ai.agent.graph.builtins

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.core.ParameterizedTypeReference

/**
 * Tests for [AgentNodes] Kotlin extensions.
 *
 * @author Sebastien Deleuze
 */
class AgentNodesExtensionsTests {

	@Test
	fun `inputType and outputType with generic types`() {
		val node = AgentNodes.builder("count")
			.inputType<List<String>>()
			.outputType<Int>()
			.action { list -> list.size }
			.build()

		assertThat(node.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(node.outputType).isEqualTo(object : ParameterizedTypeReference<Int>() {})
	}

	@Test
	fun `actionWithModel and context aware action remain reachable after chaining`() {
		val builder = AgentNodes.builder("ask")
			.inputType<String>()
			.outputType<String>()

		assertThat(builder).isInstanceOf(AgentNodes.PartialBuilderWithOutputType::class.java)
		val node = builder
			.actionWithModel { question, _ -> question }
			.build()
		assertThat(node.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		val contextAware = AgentNodes.builder("ctx")
			.inputType<String>()
			.outputType<String>()
			.action { input, _ -> input }
			.build()
		assertThat(contextAware.name).isEqualTo("ctx")
	}

}
