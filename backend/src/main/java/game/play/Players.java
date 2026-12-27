package game.play;

import java.util.List;
import java.util.UUID;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Keeps who is signed in, in the session. Only two plain texts are saved: no password or hash, and nothing that a newer
 * version of the app or a library could no longer read, because a session lasts longer than a version.
 */
@Component
class Players implements SecurityContextRepository {

	static final String GUEST_ID = "guestId";

	static final String NAME = "name";

	/** Who is signed in. */
	record Player(UUID guestId, String name) {
	}

	static SecurityContext signedIn(Player player) {
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
		return context;
	}

	@Override
	public SecurityContext loadContext(HttpRequestResponseHolder holder) {
		HttpSession session = holder.getRequest().getSession(false);
		if (session != null && session.getAttribute(GUEST_ID) instanceof String guestId && session.getAttribute(NAME) instanceof String name) {
			return signedIn(new Player(UUID.fromString(guestId), name));
		}
		return SecurityContextHolder.createEmptyContext();
	}

	@Override
	public void saveContext(SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
		if (context.getAuthentication().getPrincipal() instanceof Player player) {
			HttpSession session = request.getSession();
			session.setAttribute(GUEST_ID, player.guestId().toString());
			session.setAttribute(NAME, player.name());
		}
	}

	@Override
	public boolean containsContext(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		return session != null && session.getAttribute(GUEST_ID) != null;
	}
}
