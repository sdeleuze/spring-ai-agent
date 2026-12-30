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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.ReentrantLock;

import io.spring.streamsource.Sink;
import io.spring.streamsource.task.MultiSinkTask;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunFailedEvent;
import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;

/**
 * Dispatcher for the listeners and optional event stream of an invocation.
 *
 * <p>
 * Queue events with bounded backpressure and delay terminal stream events until listeners
 * have finished. {@link #cancel()} discards queued events and interrupts active
 * callbacks.
 *
 * <p>
 * Events from concurrent threads, such as {@link ParallelExecution} branches, are
 * published one at a time so listeners and the event stream receive them in the same
 * order.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @see AgentListener
 */
final class RunPublisher {

	/**
	 * The number of events queued for the listeners before the producer blocks.
	 */
	static final int DEFAULT_CAPACITY = 128;

	private static final Log logger = LogFactory.getLog(RunPublisher.class);

	private final @Nullable MultiSinkTask<AgentEvent> multiSink;

	private final @Nullable Sink<AgentEvent> listenersSink;

	private final List<ListenerSink> listenerSinks;

	private final @Nullable Sink<AgentEvent> streamSink;

	/**
	 * Allows one publisher at a time, preserving event order across listeners and the
	 * stream.
	 */
	private final ReentrantLock lock = new ReentrantLock();

	private volatile boolean cancelled;

	private RunPublisher(@Nullable MultiSinkTask<AgentEvent> multiSink, List<ListenerSink> listenerSinks,
			@Nullable Sink<AgentEvent> streamSink) {
		this.multiSink = multiSink;
		this.listenersSink = (multiSink != null ? multiSink.start() : null);
		this.listenerSinks = listenerSinks;
		this.streamSink = streamSink;
	}

	/**
	 * Start publishing to the given listeners, if any, and to the given stream, if any.
	 * @param listeners the listeners of the run
	 * @param streamSink the consumer of the event stream of the run, if asynchronous
	 */
	static RunPublisher start(List<AgentListener<?>> listeners, @Nullable Sink<AgentEvent> streamSink) {
		if (listeners.isEmpty()) {
			return new RunPublisher(null, List.of(), streamSink);
		}
		List<ListenerSink> listenerSinks = listeners.stream().map(ListenerSink::new).toList();
		List<Sink<AgentEvent>> sinks = List.copyOf(listenerSinks);
		MultiSinkTask<AgentEvent> multiSink;
		try {
			multiSink = MultiSinkTask.of(sinks);
		}
		catch (IllegalStateException ex) {
			// No virtual threads before Java 21
			multiSink = MultiSinkTask.of(sinks, AgentRun.PlatformThreads.EXECUTOR);
		}
		return new RunPublisher(multiSink.capacity(DEFAULT_CAPACITY), listenerSinks, streamSink);
	}

	/**
	 * Publish an event: queue it for the listeners, blocking while the queue is full, or
	 * drop it once the publisher is {@link #cancel() cancelled}, then send it to the
	 * stream, if any. The last event of a run, {@link RunCompletedEvent},
	 * {@link RunFailedEvent} or {@link RunInterruptedEvent}, reaches the stream once the
	 * listeners are done with the whole run.
	 * <p>
	 * An interrupted thread, like the one of a cancelled branch, publishes nothing and
	 * leaves the listeners and the stream open.
	 * @param event the event
	 * @throws CancellationException if the thread is interrupted, typically because the
	 * run was {@link AgentRun#cancel() cancelled}, the interrupt flag being set again
	 */
	void publish(AgentEvent event) {
		try {
			// Throws if the thread is interrupted, even if the lock is free
			this.lock.lockInterruptibly();
			try {
				if (this.listenersSink != null) {
					if (!this.cancelled) {
						this.listenersSink.send(event);
					}
					if (isLast(event)) {
						// The run can be cancelled as soon as the consumer receives the
						// last event
						completeAndAwait();
					}
				}
				if (this.streamSink != null) {
					this.streamSink.send(event);
				}
			}
			finally {
				this.lock.unlock();
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new RunCancellationException(ex);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/**
	 * End the publication once the run is over: {@link #cancel() cancel} the listeners if
	 * the run was cancelled, or else complete them and wait until they are done, so that
	 * they see the events published before a failure; then complete the stream, if any,
	 * normally or with the failure.
	 * @param failure the exception the run ended with, if any
	 */
	void end(@Nullable Throwable failure) {
		if (this.multiSink != null) {
			if (failure != null && AgentRun.isCancellation(failure)) {
				cancel();
			}
			else {
				completeAndAwait();
			}
		}
		if (this.streamSink != null) {
			if (failure == null) {
				this.streamSink.complete();
			}
			else {
				if (AgentRun.isCancellation(failure)) {
					// Restore the interrupt status, which the agent may have cleared,
					// so that the code running the producer notices the cancellation
					Thread.currentThread().interrupt();
				}
				this.streamSink.completeExceptionally(failure);
			}
		}
	}

	/**
	 * Stop notifying the listeners right away, discarding the queued events, and
	 * interrupt the listeners blocked in a callback.
	 */
	void cancel() {
		this.cancelled = true;
		if (this.multiSink != null) {
			this.multiSink.cancel();
		}
		for (ListenerSink listenerSink : this.listenerSinks) {
			listenerSink.cancel();
		}
	}

	/**
	 * End the input of the listeners and wait until they have seen everything sent, so
	 * that they are done before the consumer sees the end of the run. If interrupted
	 * while waiting, cancels the publisher and restores the interrupt status. May be
	 * called again after completion.
	 */
	private void completeAndAwait() {
		if (this.multiSink == null || this.listenersSink == null) {
			return;
		}
		this.listenersSink.complete();
		try {
			this.multiSink.awaitCompletion();
		}
		catch (InterruptedException ex) {
			cancel();
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Whether the event is the last one of a run, published by its top-level agent.
	 */
	private static boolean isLast(AgentEvent event) {
		return (event instanceof RunCompletedEvent || event instanceof RunFailedEvent
				|| event instanceof RunInterruptedEvent);
	}

	/**
	 * Adapt a listener to a {@link Sink}, isolating its failures, and tracking the thread
	 * running its callback, so that cancelling interrupts it.
	 */
	static final class ListenerSink implements Sink<AgentEvent> {

		private final AgentListener<?> listener;

		private final ReentrantLock lock = new ReentrantLock();

		private @Nullable Thread current;

		private boolean cancelled;

		ListenerSink(AgentListener<?> listener) {
			this.listener = listener;
		}

		@Override
		public void send(AgentEvent event) {
			if (!enter()) {
				return;
			}
			try {
				notify(this.listener, event);
			}
			catch (Throwable ex) {
				logger.warn("Listener " + this.listener + " failed on " + event + ", ignoring", ex);
			}
			finally {
				exit();
			}
		}

		private boolean enter() {
			this.lock.lock();
			try {
				if (this.cancelled) {
					return false;
				}
				this.current = Thread.currentThread();
				return true;
			}
			finally {
				this.lock.unlock();
			}
		}

		private void exit() {
			this.lock.lock();
			try {
				this.current = null;
				if (this.cancelled) {
					// Clear an interrupt aimed at this callback, so that it does not
					// leak to the next task of the thread
					Thread.interrupted();
				}
			}
			finally {
				this.lock.unlock();
			}
		}

		/**
		 * Interrupt the callback in progress, if any, and drop the next events.
		 */
		void cancel() {
			this.lock.lock();
			try {
				this.cancelled = true;
				if (this.current != null) {
					this.current.interrupt();
				}
			}
			finally {
				this.lock.unlock();
			}
		}

		private static <E extends AgentEvent> void notify(AgentListener<E> listener, AgentEvent event) {
			Class<E> eventType = listener.eventType();
			if (eventType.isInstance(event)) {
				listener.onEvent(eventType.cast(event));
			}
		}

		@Override
		public void complete() {
		}

		@Override
		public void completeExceptionally(Throwable cause) {
		}

		@Override
		public String toString() {
			return "ListenerSink[" + this.listener + "]";
		}

	}

}
