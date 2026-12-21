package com.bitcoinwatch.analysis.backtest;
import java.util.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.watchlist.WatchlistController;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1/market/backtests")
public class BacktestController {
    private final BacktestService service;
    public BacktestController(BacktestService service){this.service=service;}
    @PostMapping public ResponseEntity<BacktestService.Job> run(@RequestBody BacktestEngine.Request request,
            @AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value=WatchlistController.ACCOUNT_HEADER,required=false) String expected){
        request.market();
        Long owner=principal==null?null:principal.getId();
        checkAccount(request,owner,expected);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(service.start(request,owner));
    }
    @GetMapping("/{id}") public ResponseEntity<BacktestService.Job> get(@PathVariable UUID id,
            @AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value=WatchlistController.ACCOUNT_HEADER,required=false) String expected){
        Long owner=principal==null?null:principal.getId();
        if(expected!=null&&(owner==null||!owner.toString().equals(expected)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"로그인 계정이 변경되었습니다. 다시 로그인해 주세요.");
        var job=service.get(id,owner);
        checkAccount(job.request(),owner,expected);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(job);
    }
    private void checkAccount(BacktestEngine.Request request,Long owner,String expected){
        if(!request.isAlt())return;
        if(owner==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(expected==null)throw new IllegalArgumentException("알트 과거 비교에는 계정 확인 헤더가 필요해요.");
        if(!owner.toString().equals(expected))throw new ResponseStatusException(HttpStatus.CONFLICT,"로그인 계정이 변경되었습니다. 다시 로그인해 주세요.");
    }
}
