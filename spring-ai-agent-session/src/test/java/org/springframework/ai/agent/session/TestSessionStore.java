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

import org.jspecify.annotations.Nullable;

import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.jdbc.JdbcSessionRepository;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

/**
 * An empty session store, either {@code memory} or {@code jdbc}, with an embedded
 * database.
 *
 * @author Sebastien Deleuze
 */
class TestSessionStore implements AutoCloseable {

	private final @Nullable EmbeddedDatabase database;

	final SessionService sessions;

	TestSessionStore(String kind) {
		this.database = kind.equals("jdbc") ? new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
			.generateUniqueName(true)
			.addScript("classpath:org/springframework/ai/session/jdbc/schema-h2.sql")
			.build() : null;
		SessionRepository repository = (this.database != null)
				? JdbcSessionRepository.builder().dataSource(this.database).build()
				: InMemorySessionRepository.builder().build();
		this.sessions = DefaultSessionService.builder().sessionRepository(repository).build();
	}

	@Override
	public void close() {
		if (this.database != null) {
			this.database.shutdown();
		}
	}

}
