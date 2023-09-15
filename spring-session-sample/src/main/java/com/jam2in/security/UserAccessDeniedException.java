package com.jam2in.security;

public class UserAccessDeniedException extends RuntimeException {
  public UserAccessDeniedException() {
	super("cannot access with this account because it is expired or locked");
  }
}
