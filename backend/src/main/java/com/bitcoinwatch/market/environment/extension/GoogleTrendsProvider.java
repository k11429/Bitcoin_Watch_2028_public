package com.bitcoinwatch.market.environment.extension;

import org.springframework.stereotype.Component;

/** Optional adapter boundary only. No unofficial scraping, credentials, or fabricated interest values. */
@Component
public class GoogleTrendsProvider implements EnvironmentExtensionProvider {
    @Override public Kind kind() { return Kind.GOOGLE_TRENDS; }
    @Override public Observation latest() { return null; }
}
