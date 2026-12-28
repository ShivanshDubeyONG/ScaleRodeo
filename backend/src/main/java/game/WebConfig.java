package game;

import java.time.Duration;
import java.util.Locale;

import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import game.play.Board;
import game.problem.Mode;

/** Built scripts, styles and fonts have a hash in their name, so a browser may keep them. Nothing else is kept. */
@Configuration
class WebConfig implements WebMvcConfigurer {

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		registry.addResourceHandler("/assets/**")
			.addResourceLocations("classpath:/static/assets/")
			.setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
	}

	/** The mode of a match and the kind of leaderboard are part of the address, in small letters. */
	@Override
	public void addFormatters(FormatterRegistry registry) {
		registry.addConverter(String.class, Mode.class, name -> Mode.valueOf(name.toUpperCase(Locale.ROOT)));
		registry.addConverter(String.class, Board.class, name -> Board.valueOf(name.toUpperCase(Locale.ROOT)));
	}
}
