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

package org.springframework.ai.agent.session;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.CompactionStrategy;
import org.springframework.ai.session.compaction.CompactionTrigger;

/**
 * {@link RunHook} that compacts the conversation of the session of a completed run, once
 * its messages are stored. A failure is only logged, since the run completed, and the
 * compaction is attempted again after the next one.
 *
 * @author Sebastien Deleuze
 * @see SessionService#compact(String, CompactionTrigger, CompactionStrategy)
 */
final class CompactionRunHook implements RunHook {

	private static final Log logger = LogFactory.getLog(CompactionRunHook.class);

	private final SessionService sessionService;

	private final CompactionTrigger trigger;

	private final CompactionStrategy strategy;

	CompactionRunHook(SessionService sessionService, CompactionTrigger trigger, CompactionStrategy strategy) {
		this.sessionService = sessionService;
		this.trigger = trigger;
		this.strategy = strategy;
	}

	@Override
	public void onRunCompletion(Object output, ExecutionContext context) {
		String sessionId = context.getRunId().sessionId();
		try {
			this.sessionService.compact(sessionId, this.trigger, this.strategy);
		}
		catch (RuntimeException ex) {
			logger.warn("Failed to compact session '" + sessionId + "', which is attempted again after the next run",
					ex);
		}
	}

}
