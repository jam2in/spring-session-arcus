package com.jam2in.session.data.arcus;

import java.util.Map;

public class CompositeException extends RuntimeException {

	private final Map<String, Throwable> throwableMap;

	CompositeException(String message, Map<String, Throwable> throwableMap) {
		super(message, throwableMap.entrySet().iterator().next().getValue());
		this.throwableMap = throwableMap;
	}

	public Map<String, Throwable> getCauses() {
		return throwableMap;
	}
}
