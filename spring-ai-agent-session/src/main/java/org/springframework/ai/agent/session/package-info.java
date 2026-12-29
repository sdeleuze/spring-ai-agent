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

/**
 * Persistence of agent conversations, and optionally of the checkpoints to resume runs
 * from, in a Spring AI {@link org.springframework.ai.session.SessionService session}.
 *
 * @see org.springframework.ai.agent.session.SessionFeature
 */
@NullMarked
package org.springframework.ai.agent.session;

import org.jspecify.annotations.NullMarked;
