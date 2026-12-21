---
title: 시스템·데이터 구조
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 시스템·데이터 구조

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 3. 전체 시스템 구조

```text
                       DATA PROVIDERS

 Binance Spot     Upbit      Binance Futures / Bybit
      │             │                  │
      ├─────────────┼──────────────────┤
      │             │                  │
 CoinGecko        FRED           Coin Metrics
      │             │                  │
      └─────────────┴─────────┬────────┘
                              ▼

                   Windows 11 Server

                     Spring Boot
                         │
       ┌─────────────────┼────────────────────┐
       │                 │                    │
 Market Engine    Analysis Engine       User/Security
       │                 │                    │
       │          Signal Engine        Spring Security
       │                 │                    │
       │        Probability Engine             │
       │                 │                    │
       │          Backtest Engine              │
       │                 │                    │
       └────────────┬────┴───────────────┬────┘
                    ▼                    ▼
               PostgreSQL           AI Tool API
                                         │
                                         ▼
                                    AI Analyst
                                         │
                          REST / WebSocket
                                         │
                        ┌────────────────┴────────────┐
                        ▼                             ▼
                  PC Web Browser               Android APK
                       Vue                       WebView
                                                    │
                                                   FCM
```

---


## 4. 기술 스택

## Backend

```text
Java
Spring Boot
Spring Security
Spring WebSocket
JPA 또는 MyBatis
```

## Database

```text
PostgreSQL
```

## Frontend

```text
Vue
Responsive Web
```

## Android

```text
Java

WebView
Firebase Cloud Messaging
Notification
Deep Link
```

## OS

개발 및 V1 운영:

```text
Windows 11
```

---


## 72. PostgreSQL 주요 테이블

```text
USERS

USER_WATCHLIST

USER_INVESTMENT_SETTING

USER_DEVICE

USER_ALERT

USER_DASHBOARD_SETTING

PORTFOLIO_POSITION

PORTFOLIO_TRANSACTION

TRADE_PLAN

CHAT_SESSION

CHAT_MESSAGE


MARKET

CANDLE

INDICATOR

SUPPORT_RESISTANCE

MACRO_DATA

DERIVATIVES_DATA

CRYPTO_MARKET_DATA

ONCHAIN_DATA

MARKET_REGIME

SIGNAL

SIGNAL_RESULT

BACKTEST

BACKTEST_TRADE

PROVIDER_STATUS

AUDIT_LOG
```

---


## 78. 시스템 핵심 데이터 구조

```text
                    SHARED MARKET DATA
                            │
             ┌──────────────┼──────────────┐
             │              │              │
          PRICE          SIGNAL        BACKTEST
             │              │              │
             └──────────────┼──────────────┘
                            │
              ┌─────────────┼─────────────┐
              │             │             │
            USER 1        USER 2        USER 3
              │             │             │
          Portfolio      Portfolio      Portfolio
          TradePlan      TradePlan      TradePlan
          Settings       Settings       Settings
              │             │             │
              ▼             ▼             ▼
          PERSONAL      PERSONAL      PERSONAL
         AI ANALYST    AI ANALYST    AI ANALYST
```

---



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
