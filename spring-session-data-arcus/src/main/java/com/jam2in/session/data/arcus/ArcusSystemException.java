package com.jam2in.session.data.arcus;

public class ArcusSystemException extends RuntimeException {
  public ArcusSystemException(String message) {
	super(message);
  }

  public ArcusSystemException(Throwable cause) {
	super(cause);
  }
}
