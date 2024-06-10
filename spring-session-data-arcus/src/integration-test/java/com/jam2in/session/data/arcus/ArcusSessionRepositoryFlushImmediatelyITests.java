package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusHttpSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.FlushMode;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(SpringExtension.class)
@ContextConfiguration
@WebAppConfiguration
@DirtiesContext
public class ArcusSessionRepositoryFlushImmediatelyITests<S extends Session> extends AbstractArcusITests {

	@Autowired
	private SessionRepository<S> sessionRepository;

	@Test
	void savesOnCreate() {
		S created = this.sessionRepository.createSession();

		S getSession = this.sessionRepository.findById(created.getId());

		assertThat(getSession).isNotNull();
	}

	@Configuration
	@EnableArcusHttpSession(flushMode = FlushMode.IMMEDIATE)
	static class ArcusHttpSessionConfig extends BaseConfig {

	}

}
