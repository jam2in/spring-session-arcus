package com.jam2in.session.data.arcus.config.auto;

import com.jam2in.session.data.arcus.ArcusAbstractSessionRepository;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.session.FlushMode;
import org.springframework.session.SaveMode;

@ConfigurationProperties(prefix = "spring.session.arcus")
public class ArcusSessionProperties {
	/**
	 * Namespace for keys used to store sessions.
	 */
	private String prefix = ArcusAbstractSessionRepository.DEFAULT_PREFIX;

	/**
	 * Sessions flush mode. Determines when session changes are written to the session
	 * store.
	 */
	private FlushMode flushMode = FlushMode.ON_SAVE;

	/**
	 * Sessions save mode. Determines how session changes are tracked and saved to the
	 * session store.
	 */
	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	/**
	 * Type of Arcus session repository to configure.
	 */
	private RepositoryType repositoryType = RepositoryType.DEFAULT;

	public String getPrefix() {
		return this.prefix;
	}

	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}

	public FlushMode getFlushMode() {
		return this.flushMode;
	}

	public void setFlushMode(FlushMode flushMode) {
		this.flushMode = flushMode;
	}

	public SaveMode getSaveMode() {
		return this.saveMode;
	}

	public void setSaveMode(SaveMode saveMode) {
		this.saveMode = saveMode;
	}

	public RepositoryType getRepositoryType() {
		return this.repositoryType;
	}

	public void setRepositoryType(RepositoryType repositoryType) {
		this.repositoryType = repositoryType;
	}

	/**
	 * Type of Arcus session repository to autoconfigure.
	 */
	public enum RepositoryType {

		/**
		 * Auto-configure a ArcusSessionRepository.
		 */
		DEFAULT,

		/**
		 * Auto-configure a ArcusIndexedSessionRepository.
		 */
		INDEXED

	}

}

