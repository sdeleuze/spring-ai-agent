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

import org.springframework.ai.graph.Graph
import org.springframework.core.ParameterizedTypeReference

/**
 * Variant of [ToolCallLoop.builder] leveraging Kotlin reified type parameters, which
 * allows capturing generic types such as `toolCallLoop<Order, List<Item>>()`. A `String`
 * input is sent as is, any other input serialized as JSON.
 *
 * @author Sebastien Deleuze
 * @param I the input type of the graph
 * @param O the output type of the graph, asked as a structured answer unless it is `String`
 */
inline fun <reified I : Any, reified O : Any> toolCallLoop(): Graph<I, O> =
	ToolCallLoop.builder()
		.inputType(object : ParameterizedTypeReference<I>() {})
		.outputType(object : ParameterizedTypeReference<O>() {})
		.build()

/**
 * Variant of [ToolCallLoop.builder] leveraging Kotlin reified type parameters, which
 * sends the user message created by [inputMapper] from the input.
 *
 * @author Sebastien Deleuze
 * @param I the input type of the graph
 * @param O the output type of the graph, asked as a structured answer unless it is `String`
 */
inline fun <reified I : Any, reified O : Any> toolCallLoop(noinline inputMapper: (I) -> String): Graph<I, O> =
	ToolCallLoop.builder()
		.inputType(object : ParameterizedTypeReference<I>() {}, inputMapper)
		.outputType(object : ParameterizedTypeReference<O>() {})
		.build()
