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

/**
 * Create an [AttributeKey] with the given name and the type `T`, leveraging Kotlin
 * reified type parameters, like `attributeKey<String>("greeting")`. Java static methods
 * can not be extended, hence this top-level function instead of an `AttributeKey.of<T>(name)`
 * variant.
 *
 * Kotlin primitive types like [Int] use their wrapper class, matching the values stored as
 * attributes. An [AttributeKey] only keeps a [Class], so the type arguments of a generic
 * type such as `List<String>` are not checked at runtime.
 *
 * @author Sebastien Deleuze
 */
inline fun <reified T : Any> attributeKey(name: String): AttributeKey<T> = AttributeKey.of(name, T::class.java)
