package com.bitcoinwatch.market.flow;

import java.time.LocalDate;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class MarketFlowController {
    private final MarketFlowService service;
    private final MarketFlowStore store;
    private final FlowExternalStore external;
    private final java.time.Clock clock;
    private final FlowPerformance performance;
    public MarketFlowController(MarketFlowService service,MarketFlowStore store,FlowExternalStore external,java.time.Clock marketDataClock,FlowPerformance performance){this.service=service;this.store=store;this.external=external;this.clock=marketDataClock;this.performance=performance;}
    @GetMapping("/api/v1/market/btc/external-evidence")
    public ResponseEntity<java.util.List<FlowExternalStore.Entry>> external(){return noCache(external.entries(clock.instant()));}
    @PostMapping("/api/v1/admin/market/btc/external-evidence")
    public ResponseEntity<FlowExternalStore.Entry> inputExternal(@RequestBody FlowExternalStore.Input input){return noCache(external.add(input));}
    @GetMapping("/api/v1/market/btc/assessment-history/{id}/outcomes")
    public ResponseEntity<FlowPerformance.Report> outcomes(@PathVariable String id){return noCache(performance.evaluate(service.saved(id)));}
    @GetMapping("/api/v1/market/btc/assessment")
    public ResponseEntity<MarketFlowService.Report> current(){return noCache(service.report());}
    @GetMapping("/api/v1/market/btc/assessment-history/{id}")
    public ResponseEntity<MarketFlowStore.Saved> saved(@PathVariable String id){return noCache(service.saved(id));}
    @GetMapping("/api/v1/market/btc/assessment-history")
    public ResponseEntity<MarketFlowStore.HistoryPage> history(@RequestParam(defaultValue="0") int page){return noCache(store.closedHistory(page));}
    @GetMapping("/api/v1/market/btc/etf-revisions/{date}")
    public ResponseEntity<java.util.List<EtfFlows.Entry>> revisions(@PathVariable LocalDate date){return noCache(store.etfRevisions(date));}
    @PostMapping("/api/v1/admin/market/btc/etf")
    public ResponseEntity<EtfFlows.Entry> input(@RequestBody MarketFlowStore.EtfInput input,Authentication actor){
        return noCache(store.addEtf(input,actor.getName()));
    }
    private static <T> ResponseEntity<T> noCache(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
