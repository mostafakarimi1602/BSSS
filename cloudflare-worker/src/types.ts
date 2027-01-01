export interface D1PreparedStatement {
  bind(...values: unknown[]): D1PreparedStatement;
  first<T = Record<string, unknown>>(colName?: string): Promise<T | null>;
  run<T = Record<string, unknown>>(): Promise<{ success: boolean; meta: { changes?: number; last_row_id?: number } & T }>;
  all<T = Record<string, unknown>>(): Promise<{ results: T[] }>;
}

export interface D1Database {
  prepare(query: string): D1PreparedStatement;
  batch<T = unknown>(statements: D1PreparedStatement[]): Promise<T[]>;
}

export interface Env {
  DB: D1Database;
  ENVIRONMENT?: string;
  APP_PACKAGE_NAME?: string;
  VIP_PRODUCT_ID?: string;
  MYKET_PUBLIC_KEY?: string;
  MYKET_ACCESS_TOKEN?: string;
  MYKET_REQUIRE_API_VERIFY?: string;
  ENTITLEMENT_SIGNING_KEY_ID?: string;
  ENTITLEMENT_SIGNING_PRIVATE_KEY?: string;
  ENTITLEMENT_SIGNING_PUBLIC_KEYS_JSON?: string;
  RATE_LIMIT_WINDOW_SECONDS?: string;
  RATE_LIMIT_MAX_VERIFY_REQUESTS?: string;
  RATE_LIMIT_MAX_ENTITLEMENT_REQUESTS?: string;
  RATE_LIMIT_MAX_CHALLENGE_REQUESTS?: string;
  RATE_LIMIT_MAX_SIGNUP_REQUESTS?: string;
  RATE_LIMIT_MAX_RECOVER_REQUESTS?: string;
  RATE_LIMIT_MAX_WALLET_REQUESTS?: string;
  RATE_LIMIT_MAX_BUILD_REQUESTS?: string;
  SESSION_TTL_DAYS?: string;
  RECOVERY_PEPPER?: string;
  // Injectable fetch override used strictly in automated tests (undefined in production)
  __MYKET_FETCH?: typeof fetch;
}

export const EXPECTED_PACKAGE_NAME = "com.barnamehsaz.app";
export const EXPECTED_PRODUCT_ID = "BUY_VIP";
export const SIGNATURE_ALGORITHM = "ES256-DER";
export const ENTITLEMENT_SCHEMA_VERSION = 1;
export const MAX_BODY_BYTES = 16 * 1024; // 16 KB strict cap

export interface PurchaseVerificationInput {
  packageName: string;
  productId: string;
  itemType: string;
  orderId: string;
  purchaseToken: string;
  purchaseTime: number;
  purchaseState: number;
  originalJson: string;
  signature: string;
  challenge?: string;
}

export interface SignedEntitlementPayload {
  schema_version: number;
  entitlement_id: string;
  package_name: string;
  product_id: string;
  vip_status: "ACTIVE";
  issued_at: string;
  permanent: true;
  signature_algorithm: typeof SIGNATURE_ALGORITHM;
  key_id: string;
}

export interface SignedEntitlementEnvelope {
  payload_b64: string;
  signature: string;
  signature_algorithm: typeof SIGNATURE_ALGORITHM;
  key_id: string;
  payload: SignedEntitlementPayload;
}

export interface PurchaseTransactionRow {
  id: number;
  transaction_id: string;
  purchase_token_hash: string;
  product_id: string;
  package_name: string;
  purchase_state: number;
  purchase_time: number;
  verification_method: "rsa_signature" | "rsa_and_myket_api";
  verification_status: "VERIFIED" | "REVOKED";
  created_at: string;
  updated_at: string;
}

export interface VipEntitlementRow {
  id: number;
  entitlement_id: string;
  transaction_id: string;
  product_id: string;
  package_name: string;
  status: "ACTIVE" | "REVOKED";
  issued_at: string;
  created_at: string;
  updated_at: string;
}

export type ErrorCode =
  | "INVALID_METHOD"
  | "NOT_FOUND"
  | "BODY_TOO_LARGE"
  | "MALFORMED_JSON"
  | "VALIDATION_ERROR"
  | "INVALID_PACKAGE_NAME"
  | "INVALID_PRODUCT_ID"
  | "INVALID_PURCHASE_STATE"
  | "INVALID_MYKET_SIGNATURE"
  | "MYKET_API_REJECTED"
  | "MYKET_API_UNAVAILABLE"
  | "INVALID_CHALLENGE"
  | "PURCHASE_NOT_FOUND"
  | "ENTITLEMENT_REVOKED"
  | "UNAUTHORIZED"
  | "INVALID_ENTITLEMENT_SIGNATURE"
  | "RATE_LIMITED"
  | "SERVER_MISCONFIGURED"
  | "DATABASE_ERROR";
