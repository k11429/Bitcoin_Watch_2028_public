package com.bitcoinwatch.market.environment.extension;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.environment.extension.EnvironmentExtensionProvider.Kind;

@Service
public class EnvironmentExtensions {
    public record Extension(String id, String label, String status, boolean includedInRegime, String explanation) { }
    public record Context(Instant asOf, List<Extension> extensions) { }
    private final List<EnvironmentExtensionProvider> providers;
    private final Clock clock;
    public EnvironmentExtensions(List<EnvironmentExtensionProvider> providers, Clock marketDataClock) {
        this.providers = List.copyOf(providers); this.clock = marketDataClock;
    }
    public Context context() {
        return new Context(clock.instant(), Arrays.stream(Kind.values()).map(kind -> {
            String label = switch (kind) { case GOOGLE_TRENDS -> "검색 관심도"; case ETF_FLOW -> "BTC ETF 순유입"; case LIQUIDATIONS -> "실제 청산 규모"; };
            boolean adapter = providers.stream().anyMatch(p -> p.kind() == kind);
            // Registration alone cannot enable scoring; units, coverage and data quality require a versioned integration.
            return new Extension(kind.name(), label, "NOT_INTEGRATED", false,
                    (adapter ? "Provider 골격만 준비됨. " : "연결 인터페이스만 준비됨. ")
                    + "실제 수집·단위·공개시각·신선도 검증 전이며 현재 지표 확보율과 종합 판단에 포함하지 않습니다.");
        }).toList());
    }
}
