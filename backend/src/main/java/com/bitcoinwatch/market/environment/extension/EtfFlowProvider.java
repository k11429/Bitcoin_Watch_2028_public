package com.bitcoinwatch.market.environment.extension;

/** Future BTC ETF net-flow adapter. USD signed flow, not fund assets or trading volume. */
public interface EtfFlowProvider extends EnvironmentExtensionProvider {
    @Override default Kind kind() { return Kind.ETF_FLOW; }
}
