/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.Broadcaster;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.communication.AtmospherePushConnection.PushMessage;
import com.vaadin.flow.server.communication.AtmospherePushConnection.State;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.tests.util.MockUI;

/**
 * @author Vaadin Ltd
 * @since 1.0
 */
public class AtmospherePushConnectionTest {

    private MockVaadinSession vaadinSession;
    private Broadcaster broadcaster;
    private AtmosphereResource resource;
    private AtmospherePushConnection connection;

    @Before
    public void setup() throws Exception {
        vaadinSession = new MockVaadinSession();
        vaadinSession.lock();
        UI ui = new MockUI(vaadinSession);
        vaadinSession.unlock();
        broadcaster = Mockito.mock(Broadcaster.class);
        resource = Mockito.mock(AtmosphereResource.class);
        Mockito.when(resource.getBroadcaster()).thenReturn(broadcaster);
        Mockito.doAnswer(i -> {
            // Introduce a small delay to hold the lock during disconnect
            Thread.sleep(30);
            return null;
        }).when(resource).close();
        Mockito.doAnswer(i -> {
            // Introduce a small delay to hold the lock during message push
            Thread.sleep(30);
            return CompletableFuture.completedFuture(null);
        }).when(broadcaster).broadcast(ArgumentMatchers.any(),
                ArgumentMatchers.any(AtmosphereResource.class));

        connection = new AtmospherePushConnection(ui);
        connection.connect(resource);
    }

    @Test
    public void testSerialization() throws Exception {

        UI ui = Mockito.mock(UI.class);
        AtmosphereResource resource = Mockito.mock(AtmosphereResource.class);

        AtmospherePushConnection connection = new AtmospherePushConnection(ui);
        connection.connect(resource);

        Assert.assertEquals(State.CONNECTED, connection.getState());

        ByteArrayOutputStream baos = new ByteArrayOutputStream();

        new ObjectOutputStream(baos).writeObject(connection);

        connection = (AtmospherePushConnection) new ObjectInputStream(
                new ByteArrayInputStream(baos.toByteArray())).readObject();

        Assert.assertEquals(State.DISCONNECTED, connection.getState());
    }

    @Test
    public void push_sessionDestroyedWhileCreatingMessage_sendsOnlySessionExpired()
            throws Exception {
        UI ui = connection.getUI();
        vaadinSession.runWithLock(() -> {
            vaadinSession.setConfiguration(
                    vaadinSession.getService().getDeploymentConfiguration());
            ui.doInit(Mockito.mock(VaadinRequest.class),
                    vaadinSession.getNextUIid(), "foo");
            vaadinSession.addUI(ui);
            ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
            ui.getInternals().setPushConnection(connection);
            // Queued like when another thread invalidates the HTTP session
            // while this one holds the session lock
            vaadinSession.getService().fireSessionDestroy(vaadinSession);

            connection.push(false);
            return null;
        });

        Assert.assertNull(ui.getSession());
        Assert.assertEquals(State.DISCONNECTED, connection.getState());
        Mockito.verify(resource).close();
        // Only the message closing the UI is sent, before the connection is
        // closed
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(broadcaster).broadcast(captor.capture(),
                ArgumentMatchers.eq(resource));
        String sent = ((PushMessage) captor.getValue()).message;
        String prefix = "for(;;);[";
        Assert.assertTrue(sent, sent.startsWith(prefix) && sent.endsWith("]"));
        ObjectNode message = JacksonUtils
                .readTree(sent.substring(prefix.length(), sent.length() - 1));
        Assert.assertTrue(message.toString(), message.get("meta")
                .get(JsonConstants.META_SESSION_EXPIRED).asBoolean());
    }

    @Test
    public void connect_deferredResync_isSentOnReconnectWithResyncFlag()
            throws Exception {
        connection.connectionLost();

        vaadinSession.runWithLock(() -> {
            connection.pushResync();
            return null;
        });
        Mockito.verifyNoInteractions(broadcaster);

        vaadinSession.runWithLock(() -> {
            connection.connect(resource);
            connection.push(true);
            return null;
        });

        // The client ignores anything but a resync response while it waits
        // for one, so the deferred response must still be a resync.
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(broadcaster, Mockito.times(2))
                .broadcast(captor.capture(), ArgumentMatchers.eq(resource));
        String resync = "\"" + ApplicationConstants.RESYNCHRONIZE_ID
                + "\":true";
        Assert.assertTrue(((PushMessage) captor.getAllValues().get(0)).message
                .contains(resync));
        Assert.assertFalse("Only the resync response is flagged",
                ((PushMessage) captor.getAllValues().get(1)).message
                        .contains(resync));
    }

    @Test
    public void pushWhileDisconnect_disconnectedWithoutSendingMessage()
            throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        CompletableFuture.runAsync(() -> {
            try {
                vaadinSession.runWithLock(() -> {
                    connection.push();
                    return null;
                });
                latch.countDown();
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }, CompletableFuture.delayedExecutor(5, TimeUnit.MILLISECONDS))
                .exceptionally(error -> {
                    error.printStackTrace();
                    return null;
                });
        connection.disconnect();
        Assert.assertTrue("AtmospherePushConnection not disconnected",
                latch.await(2, TimeUnit.SECONDS));
        Assert.assertEquals(State.PUSH_PENDING, connection.getState());
        Mockito.verifyNoInteractions(broadcaster);
    }

    @Test
    public void disconnectWhilePush_messageSentAndThenDisconnected()
            throws Exception {
        CountDownLatch latch = new CountDownLatch(2);
        CompletableFuture.runAsync(() -> {
            try {
                vaadinSession.runWithLock(() -> {
                    CompletableFuture.runAsync(() -> {
                        connection.disconnect();
                        latch.countDown();
                    }, CompletableFuture.delayedExecutor(5,
                            TimeUnit.MILLISECONDS)).exceptionally(error -> {
                                error.printStackTrace();
                                return null;
                            });
                    connection.push();
                    return null;
                });
                latch.countDown();
            } catch (Throwable ex) {
                throw new RuntimeException(ex);
            }
        }).exceptionally(error -> {
            error.printStackTrace();
            return null;
        });

        Assert.assertTrue("Push not completed",
                latch.await(3, TimeUnit.SECONDS));
        Mockito.verify(broadcaster).broadcast(ArgumentMatchers.any(),
                ArgumentMatchers.eq(resource));
    }

    @Test
    public void disconnect_concurrentRequests_preventDeadlocks()
            throws Exception {
        // A deadlock may happen when an HTTP session is invalidated in a
        // thread, causing VaadinSession and UIs to be closed and push
        // connections to be disconnected, but a push disconnection is
        // concurrently requested by another thread.
        // This happens for example with MPR and Vaadin 8: when HTTP session is
        // invalidated Flow closes UI and disconnects PUSH. At the same time V8
        // VaadinSession is nullified on the V8 UI, that in turn spawns a thread
        // to disconnect PUSH connection.
        // So, there are two concurrent calls to disconnect; one of those
        // acquires the AtmospherePushConnection lock and the other one waits
        // for it to be released.
        // Unfortunately, it may happen that HTTP session operation also require
        // locks.
        // In the above case, a lock is held by the thread that is performing
        // session invalidation, but when AtmospherePushConnection.disconnect is
        // invoked on the other thread, it calls AtmosphereResource.close that
        // tries to access the HTTP session attributes, but it gets stuck
        // waiting for the HTTP session lock to be released.
        // At the end, there's a thread holding the AtmosphereConnection lock
        // unable to release it because it cannot complete disconnection due to
        // the HTTP session lock, that is however hold by the other thread that
        // is waiting for AtmosphereConnection lock to be released.
        ReentrantLock sessionLock = new ReentrantLock();
        Mockito.doAnswer(i -> {
            // simulate HTTP session lock attempt because of atmosphere resource
            // accesses session attributes
            // It does not wait indefinitely, but triggers an error if the lock
            // is held by the main thread
            if (sessionLock.tryLock(2, TimeUnit.SECONDS)) {
                sessionLock.unlock();
            } else {
                throw new AssertionError(
                        "Deadlock on AtmosphereResource.close");
            }
            return null;
        }).when(resource).close();

        CountDownLatch latch = new CountDownLatch(2);
        sessionLock.lock();
        CompletableFuture<Throwable> threadErrorFuture;
        try {
            // Simulate PUSH disconnection from a separate thread
            threadErrorFuture = CompletableFuture
                    .<Throwable> supplyAsync(() -> {
                        connection.disconnect();
                        latch.countDown();
                        return null;
                    }).exceptionally(t -> {
                        if (t instanceof CompletionException) {
                            return t.getCause();
                        }
                        return t;
                    });
            // Simulate main thread PUSH disconnection because of session
            // invalidation, delayed a bit to allow the other thread to start
            // disconnection
            Thread.sleep(1);
            connection.disconnect();
            latch.countDown();
        } finally {
            sessionLock.unlock();
        }

        Throwable threadError = threadErrorFuture.get(2, TimeUnit.SECONDS);
        if (threadError != null) {
            StringWriter sw = new StringWriter();
            threadError.printStackTrace(new PrintWriter(sw));
            Assert.fail("Disconnection on spawned thread failed: " + sw);
        }
        Assert.assertTrue("Disconnect calls not completed, missing "
                + latch.getCount() + " call", latch.await(3, TimeUnit.SECONDS));
        Mockito.verify(resource, Mockito.times(1)).close();
    }

    @Test
    public void pushWhileDisconnect_preventDeadlocks() throws Exception {
        // Similar motivation exposed in
        // disconnect_concurrentRequests_preventDeadlocks
        // but when a Vaadin session is unlocked as a consequence of HTTP
        // session invalidation
        ReentrantLock httpSessionLock = new ReentrantLock();
        Mockito.doAnswer(i -> {
            // simulate HTTP session lock attempt because of atmosphere resource
            // accesses session attributes
            // It does not wait indefinitely, but triggers an error if the lock
            // is held by the main thread
            if (httpSessionLock.tryLock(2, TimeUnit.SECONDS)) {
                httpSessionLock.unlock();
            } else {
                throw new AssertionError(
                        "Deadlock on AtmosphereResource.close");
            }
            return null;
        }).when(resource).close();

        CountDownLatch latch = new CountDownLatch(2);
        httpSessionLock.lock();
        CompletableFuture<Throwable> threadErrorFuture;
        try {
            // Simulate PUSH disconnection from a separate thread
            threadErrorFuture = CompletableFuture
                    .<Throwable> supplyAsync(() -> {
                        connection.disconnect();
                        latch.countDown();
                        return null;
                    }).exceptionally(t -> {
                        if (t instanceof CompletionException) {
                            return t.getCause();
                        }
                        return t;
                    });
            // Simulate main thread PUSH disconnection because of session
            // invalidation, delayed a bit to allow the other thread to start
            // disconnection
            Thread.sleep(1);
            vaadinSession.access(() -> {
                connection.push();
            });
            latch.countDown();
        } finally {
            httpSessionLock.unlock();
        }

        Throwable threadError = threadErrorFuture.get(2, TimeUnit.SECONDS);
        if (threadError != null) {
            Assert.fail("Disconnection on spawned thread failed: "
                    + threadError.getMessage());
        }
        Assert.assertTrue("Disconnect calls not completed, missing "
                + latch.getCount() + " call", latch.await(3, TimeUnit.SECONDS));
        Mockito.verify(resource, Mockito.times(1)).close();
    }

    @Test
    public void pushInterleavedWithDisconnect_preventDeadlocks()
            throws Exception {
        // Same motivation as pushWhileDisconnect_preventDeadlocks, but
        // exercises the race where push() has already read
        // disconnecting=false BEFORE a concurrent disconnect() flips it
        // to true. The AtomicBoolean guard does not protect against this
        // interleaving: disconnect() enters synchronized(lock) and
        // blocks in resource.close() waiting for the HTTP session lock
        // held by the push thread, while the push thread then blocks
        // trying to enter synchronized(lock) held by disconnect(),
        // producing a deadlock.
        ReentrantLock httpSessionLock = new ReentrantLock();
        CountDownLatch disconnectReachedClose = new CountDownLatch(1);
        Mockito.doAnswer(i -> {
            // Signal that disconnect() has entered synchronized(lock)
            // and is about to contend for the HTTP session lock.
            disconnectReachedClose.countDown();
            // simulate HTTP session lock attempt because resource.close
            // accesses session attributes; fail fast if it is still held
            // by the push thread (indicates a deadlock).
            if (httpSessionLock.tryLock(2, TimeUnit.SECONDS)) {
                httpSessionLock.unlock();
            } else {
                throw new AssertionError(
                        "Deadlock on AtmosphereResource.close");
            }
            return null;
        }).when(resource).close();

        CountDownLatch pushReachedBarrier = new CountDownLatch(1);
        CountDownLatch disconnectProceed = new CountDownLatch(1);
        AtomicBoolean paused = new AtomicBoolean(false);
        ThreadLocal<Boolean> pushThreadMarker = ThreadLocal
                .withInitial(() -> Boolean.FALSE);

        // Pause push() between the disconnecting.get() read and the
        // synchronized(lock) entry by overriding isConnected(), which is
        // called in between. Only the push thread's first call pauses,
        // so a post-fix re-check inside synchronized(lock) does not
        // re-trigger the hook.
        UI ui = Mockito.spy(new UI());
        Mockito.when(ui.getSession()).thenReturn(vaadinSession);
        AtmospherePushConnection testConnection = new AtmospherePushConnection(
                ui) {
            @Override
            public boolean isConnected() {
                boolean connected = super.isConnected();
                if (connected && pushThreadMarker.get()
                        && paused.compareAndSet(false, true)) {
                    pushReachedBarrier.countDown();
                    try {
                        disconnectProceed.await(2, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return connected;
            }
        };
        testConnection.connect(resource);

        // Dedicated executor to guarantee that push and disconnect can
        // run concurrently, independent of the common pool parallelism.
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Throwable> pushFuture = CompletableFuture
                    .supplyAsync(() -> {
                        pushThreadMarker.set(Boolean.TRUE);
                        httpSessionLock.lock();
                        try {
                            vaadinSession.runWithLock(() -> {
                                testConnection.push();
                                return null;
                            });
                            return (Throwable) null;
                        } catch (Throwable t) {
                            return t;
                        } finally {
                            httpSessionLock.unlock();
                            pushThreadMarker.remove();
                        }
                    }, executor);

            // Wait until push() has read disconnecting=false and is
            // paused just before entering synchronized(lock).
            Assert.assertTrue("Push thread did not reach the barrier",
                    pushReachedBarrier.await(2, TimeUnit.SECONDS));

            // Start a concurrent disconnect(). It will CAS disconnecting
            // from false to true, enter synchronized(lock), and then
            // attempt resource.close(), which requires the HTTP session
            // lock held by the push thread.
            CompletableFuture<Throwable> disconnectFuture = CompletableFuture
                    .supplyAsync(() -> {
                        try {
                            testConnection.disconnect();
                            return (Throwable) null;
                        } catch (Throwable t) {
                            return t;
                        }
                    }, executor);

            // Wait deterministically until disconnect() has reached
            // resource.close() before releasing the push thread.
            Assert.assertTrue("Disconnect did not reach resource.close()",
                    disconnectReachedClose.await(2, TimeUnit.SECONDS));

            // Release the push thread so it proceeds toward
            // synchronized(lock). Without the fix, it blocks here
            // forever.
            disconnectProceed.countDown();

            Throwable pushError = pushFuture.get(5, TimeUnit.SECONDS);
            Throwable disconnectError = disconnectFuture.get(5,
                    TimeUnit.SECONDS);

            if (disconnectError != null) {
                Assert.fail("Disconnect failed (likely deadlock): "
                        + disconnectError);
            }
            if (pushError != null) {
                Assert.fail("Push failed: " + pushError);
            }
        } finally {
            executor.shutdownNow();
        }
    }

}
