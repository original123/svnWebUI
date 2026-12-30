package com.cym.api;

/** 可以直接展示给用户看的错误 */
public class ApiException extends RuntimeException {
	public final int status;

	public ApiException(String msg) {
		this(400, msg);
	}

	public ApiException(int status, String msg) {
		super(msg);
		this.status = status;
	}
}
