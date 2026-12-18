import type { components } from "./schema";

type S = components["schemas"];

export type BrokerType = S["BrokerType"];
export type Broker = S["Broker"];
export type CredentialField = S["CredentialField"];
export type BrokerAccount = S["BrokerAccount"];
export type RegisterBrokerAccountRequest = S["RegisterBrokerAccountRequest"];
export type Credentials = S["Credentials"];
export type SaveCredentialsRequest = S["SaveCredentialsRequest"];
export type SyncRequest = S["SyncRequest"];
export type SyncRun = S["SyncRun"];
export type SyncStatus = S["SyncStatus"];
export type SyncAllResult = S["SyncAllResult"];
export type SkippedSync = S["SkippedSync"];
export type ClosedTrade = S["ClosedTrade"];
export type OpenPosition = S["OpenPosition"];
export type Dashboard = S["Dashboard"];
export type TradeStats = S["TradeStats"];
export type EquityPoint = S["EquityPoint"];
export type PeriodPnl = S["PeriodPnl"];
export type User = S["User"];

/** Filters shared by the trades, positions and dashboard queries. */
export interface StatsFilter {
  /** Empty or undefined = all accounts. */
  accountIds?: string[];
  /** Inclusive yyyy-MM-dd. */
  from?: string;
  /** Inclusive yyyy-MM-dd. */
  to?: string;
}

export interface TradeFilter extends StatsFilter {
  ticker?: string;
  limit?: number;
  offset?: number;
}
