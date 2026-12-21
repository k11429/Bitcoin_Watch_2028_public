package com.bitcoinwatch.system;

import java.time.Instant;

public record SystemStatusResponse(
        String service,
        String status,
        String stage,
        Instant timestamp
) {
}
