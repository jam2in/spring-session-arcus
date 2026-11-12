package com.jam2in.session.data.arcus;

/**
 * Thrown when an operation on Arcus fails, times out, or returns an unexpected result.
 */
public class ArcusSystemException extends RuntimeException {

	public ArcusSystemException(String message) {
		super(message);
	}

	public ArcusSystemException(Throwable cause) {
		super(cause);
	}

}
