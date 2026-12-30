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

import java.util.function.Consumer;

import org.springframework.util.Assert;

/**
 * Asynchronous observer of agent events of type {@code E}.
 *
 * <p>
 * Use {@link #of(Class, Consumer)} for a lambda, or a specialized interface such as
 * {@link RunListener}. A listener for {@link AgentEvent} receives all events, including
 * custom types.
 *
 * <p>
 * Each listener receives events in publication order, off the agent thread. Callbacks for
 * different events need not use the same thread. Delivery advances after all listeners
 * process an event, so a slow listener can delay the run. Listeners finish before a
 * synchronous run returns or an asynchronous run delivers its terminal event.
 * Cancellation discards pending events and interrupts listeners.
 *
 * <p>
 * Listener exceptions are logged without failing the run or disconnecting the listener.
 * Use an {@link AgentHook} or {@link AgentInterceptor} to affect execution.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @param <E> the type of the events to receive
 */
public interface AgentListener<E extends AgentEvent> {

	/**
	 * Return the event type accepted by this listener.
	 * <p>
	 * The returned type must remain constant.
	 */
	Class<E> eventType();

	/**
	 * Called with each event of type {@code E} published by the run.
	 * @param event the event
	 */
	void onEvent(E event);

	/**
	 * Create a listener of the events of the given type, typically from a lambda.
	 * @param eventType the type of the events to receive
	 * @param handler the handler of the events
	 */
	static <E extends AgentEvent> AgentListener<E> of(Class<E> eventType, Consumer<E> handler) {
		Assert.notNull(eventType, "eventType must not be null");
		Assert.notNull(handler, "handler must not be null");
		return new AgentListener<>() {

			@Override
			public Class<E> eventType() {
				return eventType;
			}

			@Override
			public void onEvent(E event) {
				handler.accept(event);
			}

			@Override
			public String toString() {
				return "AgentListener<" + eventType.getSimpleName() + ">[" + handler + "]";
			}

		};
	}

}
