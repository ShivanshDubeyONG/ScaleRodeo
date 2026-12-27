package game.play;

import java.util.UUID;

import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.CookieSerializer.CookieValue;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

/** Makes a request come from a player with an account, for tests that are not about signing in. */
final class SignedIn {

	static RequestPostProcessor as(UUID guest) {
		return request -> {
			WebApplicationContext app = WebApplicationContextUtils.getRequiredWebApplicationContext(request.getServletContext());
			SessionRepository<?> sessions = app.getBean(SessionRepository.class);
			MockHttpServletResponse signIn = new MockHttpServletResponse();
			app.getBean(CookieSerializer.class).writeCookieValue(new CookieValue(request, signIn, save(sessions, guest)));
			request.setCookies(signIn.getCookies());
			return request;
		};
	}

	private static <S extends Session> String save(SessionRepository<S> sessions, UUID guest) {
		S session = sessions.createSession();
		session.setAttribute(Players.GUEST_ID, guest.toString());
		session.setAttribute(Players.NAME, "tester");
		sessions.save(session);
		return session.getId();
	}

	private SignedIn() {
	}
}
