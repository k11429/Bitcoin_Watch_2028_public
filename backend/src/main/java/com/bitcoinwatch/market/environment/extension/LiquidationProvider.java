package com.bitcoinwatch.market.environment.extension;

/** Future observed liquidation adapter. USD notional with venue/side/window; OI decline is not a substitute. */
public interface LiquidationProvider extends EnvironmentExtensionProvider {
    @Override default Kind kind() { return Kind.LIQUIDATIONS; }
}
