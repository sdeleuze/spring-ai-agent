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

import org.springframework.core.ParameterizedTypeReference

/**
 * Extension for [AgentNodes.PartialBuilder.inputType] providing an `inputType<Foo>()` variant
 * leveraging Kotlin reified type parameters, which allows capturing generic types such
 * as `inputType<List<String>>()`. It returns a [AgentNodesPartialBuilderWithInputType], which provides an
 * `outputType<Foo>()` variant as well.
 *
 * @author Sebastien Deleuze
 */
inline fun <reified I : Any> AgentNodes.PartialBuilder.inputType(): AgentNodesPartialBuilderWithInputType<I> =
	AgentNodesPartialBuilderWithInputType(inputType(object : ParameterizedTypeReference<I>() {}))

/**
 * Kotlin wrapper of [AgentNodes.PartialBuilderWithInputType], returned by the `inputType<Foo>()` extension.
 *
 * Kotlin does not support partially specified type arguments, so an extension function
 * of AgentNodes.PartialBuilderWithInputType would have to declare the input type as a second type parameter, leading
 * to `outputType<_, Foo>()`. Declaring `outputType` as a member of this wrapper allows
 * `outputType<Foo>()`, leveraging Kotlin reified type parameters to capture generic types
 * such as `outputType<List<String>>()`.
 * It preserves the context-aware builder stages (`action` and `actionWithModel`) that the
 * generic `Node` extensions would lose.
 *
 * @author Sebastien Deleuze
 */
class AgentNodesPartialBuilderWithInputType<I : Any>(@PublishedApi internal val delegate: AgentNodes.PartialBuilderWithInputType<I>) {

	inline fun <reified O : Any> outputType(): AgentNodes.PartialBuilderWithOutputType<I, O> =
		delegate.outputType(object : ParameterizedTypeReference<O>() {})

	fun <O : Any> outputType(clazz: Class<O>): AgentNodes.PartialBuilderWithOutputType<I, O> = delegate.outputType(clazz)

	fun <O : Any> outputType(type: ParameterizedTypeReference<O>): AgentNodes.PartialBuilderWithOutputType<I, O> = delegate.outputType(type)

}
