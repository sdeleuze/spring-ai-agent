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

package org.springframework.ai.agent;

import java.util.concurrent.CancellationException;

/**
 * Thrown by the {@link RunPublisher} or a {@link ParallelExecution} of a
 * {@link AgentRun#cancel() cancelled} run, whose thread is interrupted, so that a
 * {@link CancellationException} thrown by the code of the run, like a cancelled future,
 * is a failure rather than a cancellation, see
 * {@link AgentRun#isCancellation(Throwable)}.
 *
 * @author Sebastien Deleuze
 */
final class RunCancellationException extends CancellationException {

	RunCancellationException(InterruptedException cause) {
		super("Agent run cancelled");
		initCause(cause);
	}

}
