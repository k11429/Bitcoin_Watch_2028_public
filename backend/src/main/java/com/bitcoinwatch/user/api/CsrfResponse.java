package com.bitcoinwatch.user.api;

public record CsrfResponse(String headerName, String parameterName, String token) {
}
