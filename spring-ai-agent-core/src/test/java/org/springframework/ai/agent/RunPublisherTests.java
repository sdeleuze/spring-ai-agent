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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import io.spring.streamsource.BlockingQueueExchange;
import io.spring.streamsource.Sink;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunPublisher.ListenerSink;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link RunPublisher}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
@ExtendWith(OutputCaptureExtension.class)
class RunPublisherTests {

	@Test
	@Timeout(10)
	void cancelInterruptsTheCallbackInProgressWithoutLeavingAStaleInterrupt() throws Exception {
		CountDownLatch blocked = new CountDownLatch(1);
		AtomicBoolean interrupted = new AtomicBoolean();
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		ListenerSink sink = new ListenerSink(AgentListener.of(AgentEvent.class, event -> {
			received.add(event);
			blocked.countDown();
			try {
				Thread.sleep(60_000);
			}
			catch (InterruptedException ex) {
				interrupted.set(true);
				// Restoring the interrupt status, as callbacks typically do
				Thread.currentThread().interrupt();
			}
		}));
		Thread canceller = new Thread(() -> {
			try {
				if (blocked.await(5, TimeUnit.SECONDS)) {
					sink.cancel();
				}
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		});
		canceller.start();

		// The callback runs on this thread, as it would on a thread of the publisher
		sink.send(new TestEvent("first"));
		canceller.join();

		assertThat(interrupted).isTrue();
		// The thread can run the next task, typically on a pool before Java 21
		assertThat(Thread.currentThread().isInterrupted()).isFalse();
		sink.send(new TestEvent("second"));
		assertThat(received).containsExactly(new TestEvent("first"));
	}

	@Test
	void failingListenerIsLoggedAndStaysConnected(CapturedOutput output) {
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		AgentListener<AgentEvent> listener = AgentListener.of(AgentEvent.class, event -> {
			received.add(event);
			throw new IllegalStateException("broken listener");
		});
		RunPublisher publisher = RunPublisher.start(List.of(listener), null);

		publisher.publish(new TestEvent("first"));
		publisher.publish(new TestEvent("second"));
		publisher.end(null);

		assertThat(received).containsExactly(new TestEvent("first"), new TestEvent("second"));
		assertThat(output).contains("Listener " + listener + " failed on TestEvent[path=first]")
			.contains("broken listener");
	}

	@Test
	void eventsPublishedAfterCancellationAreDropped() {
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		RunPublisher publisher = RunPublisher.start(List.of(AgentListener.of(AgentEvent.class, received::add)), null);

		publisher.cancel();
		publisher.publish(new TestEvent("dropped"));
		publisher.end(null);

		assertThat(received).isEmpty();
	}

	@Test
	@Timeout(10)
	void lastEventReachesTheStreamOnceTheListenersAreDone() {
		AtomicBoolean listenerDone = new AtomicBoolean();
		AgentListener<RunCompletedEvent> slowListener = AgentListener.of(RunCompletedEvent.class, event -> {
			try {
				Thread.sleep(200);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			listenerDone.set(true);
		});
		List<Boolean> listenerDoneOnReceipt = new CopyOnWriteArrayList<>();
		RecordingSink streamSink = new RecordingSink() {

			@Override
			public void send(AgentEvent event) {
				super.send(event);
				listenerDoneOnReceipt.add(listenerDone.get());
			}

		};
		RunPublisher publisher = RunPublisher.start(List.of(slowListener), streamSink);
		RunCompletedEvent completed = new RunCompletedEvent("", RunIdentification.random(),
				new AgentRunResult<>(RunIdentification.random(), "done", List.of(), new DefaultUsage(0, 0)));

		publisher.publish(new TestEvent("first"));
		publisher.publish(completed);
		publisher.end(null);

		assertThat(streamSink.received).containsExactly(new TestEvent("first"), completed);
		assertThat(listenerDoneOnReceipt).containsExactly(false, true);
		assertThat(streamSink.completed).isTrue();
	}

	@Test
	void publisherWithoutListenersForwardsToTheStreamAndCompletesIt() {
		RecordingSink streamSink = new RecordingSink();
		RunPublisher publisher = RunPublisher.start(List.of(), streamSink);

		publisher.publish(new TestEvent("first"));
		publisher.publish(new TestEvent("second"));
		publisher.end(null);

		assertThat(streamSink.received).containsExactly(new TestEvent("first"), new TestEvent("second"));
		assertThat(streamSink.completed).isTrue();
		assertThat(streamSink.failure).isNull();
	}

	@Test
	void endWithFailureCompletesTheStreamExceptionally() {
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		RecordingSink streamSink = new RecordingSink();
		RunPublisher publisher = RunPublisher.start(List.of(AgentListener.of(AgentEvent.class, received::add)),
				streamSink);
		IllegalStateException failure = new IllegalStateException("boom");

		publisher.publish(new TestEvent("first"));
		publisher.end(failure);

		// The listeners see the events published before the failure
		assertThat(received).containsExactly(new TestEvent("first"));
		assertThat(streamSink.received).containsExactly(new TestEvent("first"));
		assertThat(streamSink.completed).isFalse();
		assertThat(streamSink.failure).isSameAs(failure);
	}

	@Test
	@Timeout(10)
	void publishingFromAnInterruptedThreadLeavesTheListenersAndTheStreamToTheOtherThreads() throws Exception {
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		BlockingQueueExchange<AgentEvent> stream = new BlockingQueueExchange<>(4);
		RunPublisher publisher = RunPublisher.start(List.of(AgentListener.of(AgentEvent.class, received::add)), stream);
		AtomicReference<RuntimeException> failure = new AtomicReference<>();
		AtomicBoolean interruptedAfter = new AtomicBoolean();

		// Like a cancelled parallel branch
		Thread cancelled = new Thread(() -> {
			Thread.currentThread().interrupt();
			try {
				publisher.publish(new TestEvent("cancelled"));
			}
			catch (RuntimeException ex) {
				failure.set(ex);
			}
			interruptedAfter.set(Thread.currentThread().isInterrupted());
		});
		cancelled.start();
		cancelled.join();
		publisher.publish(new TestEvent("next"));
		publisher.end(null);

		assertThat(failure.get()).isInstanceOf(RunCancellationException.class);
		assertThat(interruptedAfter).isTrue();
		assertThat(received).containsExactly(new TestEvent("next"));
		assertThat(stream.receiveNext()).isTrue();
		assertThat(stream.next()).isEqualTo(new TestEvent("next"));
		// Completed normally
		assertThat(stream.receiveNext()).isFalse();
	}

	@Test
	@Timeout(10)
	void interruptingAThreadBlockedOnAFullStreamLeavesTheStreamOpen() throws Exception {
		BlockingQueueExchange<AgentEvent> stream = new BlockingQueueExchange<>(1);
		RunPublisher publisher = RunPublisher.start(List.of(), stream);
		AtomicReference<RuntimeException> failure = new AtomicReference<>();
		publisher.publish(new TestEvent("first"));

		// Like a parallel branch cancelled while blocked on the stream
		Thread blocked = new Thread(() -> {
			try {
				publisher.publish(new TestEvent("blocked"));
			}
			catch (RuntimeException ex) {
				failure.set(ex);
			}
		});
		blocked.start();
		while (blocked.getState() != Thread.State.WAITING) {
			Thread.onSpinWait();
		}
		blocked.interrupt();
		blocked.join();

		assertThat(failure.get()).isInstanceOf(CancellationException.class);
		assertThat(stream.receiveNext()).isTrue();
		assertThat(stream.next()).isEqualTo(new TestEvent("first"));
		publisher.publish(new TestEvent("third"));
		publisher.end(null);
		assertThat(stream.receiveNext()).isTrue();
		assertThat(stream.next()).isEqualTo(new TestEvent("third"));
		assertThat(stream.receiveNext()).isFalse();
	}

	@Test
	@Timeout(10)
	void concurrentPublishersReachTheListenersAndTheStreamInTheSameOrder() throws Exception {
		List<AgentEvent> received = new CopyOnWriteArrayList<>();
		RecordingSink streamSink = new RecordingSink();
		RunPublisher publisher = RunPublisher.start(List.of(AgentListener.of(AgentEvent.class, received::add)),
				streamSink);
		CountDownLatch start = new CountDownLatch(1);
		List<Thread> threads = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			String name = "thread-" + i;
			Thread thread = new Thread(() -> {
				try {
					start.await();
					for (int j = 0; j < 100; j++) {
						publisher.publish(new TestEvent(name + "/" + j));
					}
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			thread.start();
			threads.add(thread);
		}
		start.countDown();
		for (Thread thread : threads) {
			thread.join();
		}
		publisher.end(null);

		assertThat(received).hasSize(400);
		assertThat(streamSink.received).containsExactlyElementsOf(received);
		// Each thread publishes its events in order
		assertThat(received.stream().map(AgentEvent::path).filter(path -> path.startsWith("thread-0/")))
			.containsExactlyElementsOf(IntStream.range(0, 100).mapToObj(j -> "thread-0/" + j).toList());
	}

	private record TestEvent(String path) implements AgentEvent {
	}

	private static class RecordingSink implements Sink<AgentEvent> {

		final List<AgentEvent> received = new CopyOnWriteArrayList<>();

		volatile boolean completed;

		volatile @Nullable Throwable failure;

		@Override
		public void send(AgentEvent event) {
			this.received.add(event);
		}

		@Override
		public void complete() {
			this.completed = true;
		}

		@Override
		public void completeExceptionally(Throwable cause) {
			this.failure = cause;
		}

	}

}
