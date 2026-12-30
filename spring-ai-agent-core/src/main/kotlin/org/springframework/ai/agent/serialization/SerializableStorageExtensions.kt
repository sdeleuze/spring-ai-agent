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

package org.springframework.ai.agent.serialization

import org.springframework.core.ParameterizedTypeReference

/**
 * Create a [SerializableStorage.Key] with the given name, capturing the type `T`
 * leveraging Kotlin reified type parameters, which allows generic types such as
 * `storageKey<List<String>>("names")`. Java static methods can not be extended, hence
 * this top-level function instead of a `Key.of<T>(name)` variant.
 *
 * @author Sebastien Deleuze
 */
inline fun <reified T : Any> storageKey(name: String): SerializableStorage.Key<T> =
	SerializableStorage.Key.of(name, object : ParameterizedTypeReference<T>() {})
