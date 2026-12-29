package game.play;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;

import game.engine.Balance;
import game.play.Errors.Refused;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.websocket.CloseReason;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.PongMessage;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;

/**
 * Open connections to browsers. They carry signals only, never what is in a match: a browser that gets one asks for the match
 * again, like after a reload. So a signal that is lost, late or doubled does no harm.
 */
@Component
class Sockets {

	private static final Logger LOG = LoggerFactory.getLogger(Sockets.class);

	private final Balance.Live rules;

	private final Set<Line> lines = ConcurrentHashMap.newKeySet();

	private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("live-clock").factory());

	private final ExecutorService work = Executors.newVirtualThreadPerTaskExecutor();

	Sockets(Balance balance) {
		this.rules = balance.live();
		clock.scheduleWithFixedDelay(() -> lines.forEach(line -> work.execute(line::ask)), rules.askSeconds(), rules.askSeconds(), TimeUnit.SECONDS);
	}

	/** Runs something soon, away from the caller. */
	void now(Runnable task) {
		work.execute(() -> run(task));
	}

	ScheduledFuture<?> later(long ms, Runnable task) {
		return clock.schedule(() -> now(task), ms, TimeUnit.MILLISECONDS);
	}

	private static void run(Runnable task) {
		try {
			task.run();
		}
		catch (RuntimeException failed) {
			LOG.error("Live match work failed", failed);
		}
	}

	/**
	 * Turns a request into a connection. Whoever calls this has checked who is asking.
	 *
	 * @param opened gets the connection once it is there
	 * @param closed gets it once it is gone, exactly one time after {@code opened}
	 */
	void accept(HttpServletRequest request, HttpServletResponse response, Consumer<Line> opened, Consumer<Line> closed) {
		if (!"websocket".equalsIgnoreCase(request.getHeader(HttpHeaders.UPGRADE))) {
			throw new Refused(HttpStatus.UPGRADE_REQUIRED, "no_socket", "This address is for the live connection only.");
		}
		// Browsers send cookies along from any page, and always say which page it is.
		if (CorsUtils.isCorsRequest(request)) {
			throw new Refused(HttpStatus.FORBIDDEN, "other_site", "Open Scale Rodeo itself to play.");
		}
		Line line = new Line(opened, closed);
		ServerEndpointConfig config = ServerEndpointConfig.Builder.create(Line.class, request.getRequestURI())
			.configurator(new ServerEndpointConfig.Configurator() {
				@Override
				public <T> T getEndpointInstance(Class<T> type) {
					return type.cast(line);
				}
			})
			.build();
		ServerContainer container = (ServerContainer) request.getServletContext().getAttribute(ServerContainer.class.getName());
		try {
			container.upgradeHttpToWebSocket(request, response, config, Map.of());
		}
		catch (IOException | DeploymentException failed) {
			throw new IllegalStateException(failed);
		}
	}

	/** So browsers connect again at once when the server restarts. */
	@PreDestroy
	void stop() {
		clock.shutdownNow();
		lines.forEach(line -> line.end(CloseCodes.SERVICE_RESTART));
		work.shutdown();
	}

	/** One connection, from one tab. */
	class Line extends Endpoint {

		private final Consumer<Line> opened;

		private final Consumer<Line> closed;

		private final AtomicBoolean ended = new AtomicBoolean();

		private volatile Session session;

		private volatile long heardAt;

		private Line(Consumer<Line> opened, Consumer<Line> closed) {
			this.opened = opened;
			this.closed = closed;
		}

		@Override
		public void onOpen(Session session, EndpointConfig config) {
			this.session = session;
			session.setMaxTextMessageBufferSize(64); // nothing is expected from a browser
			session.addMessageHandler(PongMessage.class, pong -> heardAt = System.nanoTime());
			heardAt = System.nanoTime();
			lines.add(this);
			run(() -> opened.accept(this));
		}

		@Override
		public void onClose(Session session, CloseReason reason) {
			gone();
		}

		@Override
		public void onError(Session session, Throwable error) {
			gone();
		}

		private void gone() {
			if (ended.compareAndSet(false, true)) {
				lines.remove(this);
				run(() -> closed.accept(this));
			}
		}

		void send(String signal) {
			work.execute(() -> write(() -> session.getBasicRemote().sendText(signal)));
		}

		/** @param last sent before closing, null for nothing */
		void end(String last) {
			work.execute(() -> {
				if (last != null) {
					write(() -> session.getBasicRemote().sendText(last));
				}
				end(CloseCodes.NORMAL_CLOSURE);
			});
		}

		private void ask() {
			if (System.nanoTime() - heardAt > TimeUnit.SECONDS.toNanos(rules.silentSeconds())) {
				gone(); // first, because closing a dead connection can take long
				end(CloseCodes.GOING_AWAY);
				return;
			}
			write(() -> session.getBasicRemote().sendPing(ByteBuffer.allocate(0)));
		}

		private void end(CloseCodes code) {
			try {
				session.close(new CloseReason(code, null));
			}
			catch (IOException | IllegalStateException alreadyClosed) {
				gone();
			}
		}

		/** One at a time, because a connection takes no two messages at once. */
		private synchronized void write(Write message) {
			try {
				if (session.isOpen()) {
					message.send();
				}
			}
			catch (IOException | IllegalStateException broken) {
				end(CloseCodes.GOING_AWAY);
			}
		}
	}

	private interface Write {
		void send() throws IOException;
	}
}
