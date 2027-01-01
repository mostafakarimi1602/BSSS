export const COIN_PACKAGE_AMOUNTS = {
  BUY_COINS5: 5,
  BUY_COINS9: 9,
  BUY_COINS12: 12,
  BUY_COINS16: 16,
} as const;

export const MONTHLY_SUBSCRIPTION_PRODUCT_ID = "BUY_MONTH" as const;

export type CoinProductId = keyof typeof COIN_PACKAGE_AMOUNTS;
export type BarnamehSazWalletProductId = CoinProductId | typeof MONTHLY_SUBSCRIPTION_PRODUCT_ID;

export const ALL_WALLET_PRODUCT_IDS: readonly BarnamehSazWalletProductId[] = [
  "BUY_COINS5",
  "BUY_COINS9",
  "BUY_COINS12",
  "BUY_COINS16",
  "BUY_MONTH",
];

export const INITIAL_FREE_COINS = 3;
export const MONTHLY_SUBSCRIPTION_DURATION_DAYS = 30;
/**
 * Explicit BUY_MONTH policy (Phase 10.2):
 * - Manual one-time 30-day in-app purchase (`item_type = "inapp"` ONLY; `"subs"` rejected).
 * - NO automatic renewal.
 * - Stacking policy (preserved from Phase 10.1): a genuine NEW BUY_MONTH transaction purchased
 *   while an existing subscription is still ACTIVE extends `current_period_end` by +30 UTC days
 *   (preserving `current_period_start`). If expired/none/revoked, starts at `now` and ends at `now + 30 UTC days`.
 * - Duplicate/restored transactions are idempotent and NEVER extend expiry.
 */
export const MONTHLY_SUBSCRIPTION_STACKING_POLICY = "EXTEND_FROM_ACTIVE_END" as const;
export const WALLET_ITEM_TYPE_INAPP = "inapp" as const;
export const BUILD_RESERVATION_TTL_SECONDS = 15 * 60; // 15 minutes
export const DEFAULT_SESSION_TTL_DAYS = 30;
export const RECOVERY_HASH_VERSION = 1;
export const RECOVERY_PBKDF2_ITERATIONS = 100_000;

export function isWalletProductId(value: string): value is BarnamehSazWalletProductId {
  return (ALL_WALLET_PRODUCT_IDS as readonly string[]).includes(value);
}

export function isCoinProductId(value: string): value is CoinProductId {
  return Object.prototype.hasOwnProperty.call(COIN_PACKAGE_AMOUNTS, value);
}

export function coinAmountForProduct(productId: BarnamehSazWalletProductId): number {
  return isCoinProductId(productId) ? COIN_PACKAGE_AMOUNTS[productId] : 0;
}

export type WalletLedgerType =
  | "INITIAL_GRANT"
  | "PURCHASE"
  | "BUILD_RESERVATION"
  | "BUILD_REFUND"
  | "ADMIN_ADJUSTMENT";

export type WalletErrorCode =
  | "INVALID_METHOD"
  | "NOT_FOUND"
  | "BODY_TOO_LARGE"
  | "MALFORMED_JSON"
  | "VALIDATION_ERROR"
  | "INVALID_ITEM_TYPE"
  | "INVALID_PACKAGE_NAME"
  | "INVALID_PRODUCT_ID"
  | "INVALID_PURCHASE_STATE"
  | "INVALID_MYKET_SIGNATURE"
  | "MYKET_API_REJECTED"
  | "MYKET_API_UNAVAILABLE"
  | "CHALLENGE_REQUIRED"
  | "CHALLENGE_EXPIRED"
  | "INVALID_CHALLENGE"
  | "RECOVERY_OWNERSHIP_UNVERIFIABLE"
  | "PURCHASE_NOT_FOUND"
  | "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT"
  | "ENTITLEMENT_REVOKED"
  | "UNAUTHORIZED"
  | "INVALID_RECOVERY_CODE"
  | "ACCOUNT_SUSPENDED"
  | "INSUFFICIENT_COINS"
  | "RESERVATION_NOT_FOUND"
  | "RESERVATION_EXPIRED"
  | "RESERVATION_STATE_CONFLICT"
  | "RATE_LIMITED"
  | "SERVER_MISCONFIGURED"
  | "DATABASE_ERROR"
  | "DEPRECATED_ENDPOINT";

export interface UserRow {
  id: string;
  created_at: string;
  updated_at: string;
  status: "ACTIVE" | "SUSPENDED";
  recovery_code_hash: string;
  recovery_lookup_hash: string;
  recovery_hash_version: number;
  account_version: number;
}

export interface AuthSessionRow {
  id: number;
  session_id: string;
  user_id: string;
  token_hash: string;
  account_version: number;
  created_at: string;
  expires_at: string;
  revoked_at: string | null;
  last_used_at: string;
}

export interface WalletRow {
  user_id: string;
  coin_balance: number;
  reserved_balance: number;
  created_at: string;
  updated_at: string;
}

export interface CoinLedgerRow {
  id: number;
  user_id: string;
  transaction_type: WalletLedgerType;
  amount: number;
  balance_after: number;
  reference_id: string;
  idempotency_key: string;
  metadata_json: string | null;
  created_at: string;
}

export interface WalletPurchaseRow {
  id: number;
  transaction_id: string;
  purchase_token_hash: string;
  user_id: string;
  product_id: BarnamehSazWalletProductId;
  item_type: "inapp";
  package_name: string;
  coins_granted: number;
  purchase_state: number;
  purchase_time: number;
  verification_method: "rsa_signature" | "rsa_and_myket_api";
  verification_status: "VERIFIED" | "REVOKED";
  idempotency_key: string;
  created_at: string;
  updated_at: string;
}

export interface UserSubscriptionRow {
  user_id: string;
  product_id: typeof MONTHLY_SUBSCRIPTION_PRODUCT_ID;
  status: "ACTIVE" | "EXPIRED" | "REVOKED";
  current_period_start: string;
  current_period_end: string;
  last_transaction_id: string;
  updated_at: string;
}

export interface BuildReservationRow {
  reservation_id: string;
  user_id: string;
  authorization_type: "COIN" | "SUBSCRIPTION";
  reserved_coins: 0 | 1;
  status: "RESERVED" | "COMPLETED" | "CANCELLED" | "EXPIRED";
  idempotency_key: string;
  complete_idempotency_key: string | null;
  cancel_idempotency_key: string | null;
  expires_at: string;
  created_at: string;
  completed_at: string | null;
  cancelled_at: string | null;
  updated_at: string;
}

export interface WalletPurchaseInput {
  packageName: string;
  productId: BarnamehSazWalletProductId;
  itemType: "inapp";
  orderId: string;
  purchaseToken: string;
  purchaseTime: number;
  purchaseState: number;
  developerPayload: string;
  originalJson: string;
  signature: string;
  challenge?: string;
}

export interface BuildAuthorizationPayload {
  schema_version: number;
  reservation_id: string;
  user_id: string;
  authorization_type: "COIN" | "SUBSCRIPTION";
  cost_coins: 0 | 1;
  issued_at: string;
  expires_at: string;
  signature_algorithm: "ES256-DER";
  key_id: string;
}
