package com.bitcoinwatch.analysis.timing;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistController;
import com.bitcoinwatch.watchlist.WatchlistStore;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1/market/timing")
public class TimingController {
    private final TimingService service;
    private final WatchlistStore watchlist;
    private final AltRuleHistoryService histories;
    public TimingController(TimingService service,WatchlistStore watchlist,AltRuleHistoryService histories){this.service=service;this.watchlist=watchlist;this.histories=histories;}
    @GetMapping
    public ResponseEntity<TimingService.Feed> get(@RequestParam MultiValueMap<String,String> query,
            @AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value=WatchlistController.ACCOUNT_HEADER,required=false) String expected){
        if(query.size()!=2||query.get("provider")==null||query.get("symbol")==null||query.get("provider").size()!=1||query.get("symbol").size()!=1)throw new IllegalArgumentException("거래소와 종목을 각각 한 번만 지정해 주세요.");
        var market=WatchlistCatalog.find(query.getFirst("provider"),query.getFirst("symbol"));
        if ("BTC".equals(market.asset())) return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.analyze(market.provider().name(),market.symbol()));
        if (principal==null||principal.getId()==null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (expected==null) throw new IllegalArgumentException("알트 분석에는 계정 확인 헤더가 필요해요.");
        if (!principal.getId().toString().equals(expected)) throw new ResponseStatusException(HttpStatus.CONFLICT,"로그인 계정이 변경되었습니다. 다시 로그인해 주세요.");
        if(watchlist.list(principal.getId()).stream().noneMatch(e->e.provider().equals(market.provider().name())&&e.symbol().equals(market.symbol())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"내 관심목록에 등록된 종목만 분석할 수 있어요.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.analyzeAlt(market,principal.getId(),histories.view(market)));
    }
}
