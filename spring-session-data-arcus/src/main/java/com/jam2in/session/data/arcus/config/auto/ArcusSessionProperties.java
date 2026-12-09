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

	/**
	 * ZooKeeper address of the Arcus cluster. Used only when the ArcusClientPool is created from properties.
	 */
	private String address = "127.0.0.1:2181";

	/**
	 * Arcus service code. If set, an ArcusClientPool is created unless an ArcusClientPool bean is registered.
	 */
	private String serviceCode;

	/**
	 * Number of clients in the ArcusClientPool. Used only when the ArcusClientPool is created from properties.
	 */
	private int poolSize = 4;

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

	public String getAddress() {
		return this.address;
	}

	public void setAddress(String address) {
		this.address = address;
	}

	public String getServiceCode() {
		return this.serviceCode;
	}

	public void setServiceCode(String serviceCode) {
		this.serviceCode = serviceCode;
	}

	public int getPoolSize() {
		return this.poolSize;
	}

	public void setPoolSize(int poolSize) {
		this.poolSize = poolSize;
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

