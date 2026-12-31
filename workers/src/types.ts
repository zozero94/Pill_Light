import type {
  GeminiRegionProxy,
} from "./gemini-region-proxy";

export type WorkerEnv = Env & {
  GEMINI_API_KEY: string;
  MFDS_SERVICE_KEY: string;
  CORRECTION_SIGNING_SECRET?: string;
  GEMINI_PROXY?: DurableObjectNamespace<GeminiRegionProxy>;
};

export type GeminiOcrTier = "fast" | "accurate";

export interface DrugSummaryDto {
  itemSeq: string;
  name: string;
  ingredientCode: string;
  ingredientName: string;
  efficacyGroup: string;
  drugClass: string;
  oneLineEfficacy: string;
  cautionTag: string | null;
  isExtendedRelease: boolean;
  pillImageUrl: string | null;
  catalogRevision: string | null;
}

export interface ContraindicationPairDto {
  codeA: string;
  codeB: string;
  reason: string;
}

export interface ScannedDrugDosageDto {
  itemSeq: string;
  dailyCount?: number;
  totalDays?: number;
}

export interface BagParseRequest {
  imageBase64?: unknown;
  mimeType?: unknown;
}

export interface ParseDiagnosticsDto {
  modelUsed: string;
  rawCandidateCount: number;
  acceptedCount: number;
  droppedCautionCount: number;
  droppedUngroundedCount: number;
  mfdsMatchedCount: number;
  unmatchedFallbackCount: number;
  mfdsBrandMismatchBlockedCount: number;
  pillImageCount: number;
  nonPillFormCount: number;
  mfdsTimeoutCount: number;
  latencyMs: number;
}

export interface MfdsFetchResult {
  items: Array<Record<string, unknown>>;
  failed: boolean;
}

export interface DrugRow {
  item_seq: string;
  item_name: string;
  ingr_code: string | null;
  ingr_name: string | null;
  efficacy_group: string | null;
  one_line_efficacy: string | null;
  caution_tag: string | null;
  pill_image_url: string | null;
  is_extended_release: number;
  catalog_revision: string | null;
  updated_at: string;
}

export interface DurRuleRow {
  ingr_code_a: string;
  ingr_code_b: string;
  reason: string;
}

export interface UnmatchedDrugEntry {
  rawName: string;
  strippedQuery: string;
  reason: "mfds_no_match" | "brand_mismatch";
}

export interface OcrCorrectionEntry {
  rawName: string;
  matchedItemSeq: string;
  matchedName: string;
  visualCost: number;
  source?: "auto" | "user_manual";
}

export interface DrugMasterRow {
  item_seq: string;
  item_name: string;
  stem: string;
  stem_len: number;
  form_cat: string;
  is_er: number;
  dosage_key: string;
  ingr_name: string;
  drug_class: string;
  pill_image_url: string | null;
  permit_date: string | null;
}

export interface TypoBudget {
  remaining: number;
  subrequestRemaining?: number;
}

export interface DurReadyFlags {
  efcyMasterReady: boolean;
  durMasterReady: boolean;
}

export interface DrugDurInfoRow {
  item_seq: string;
  ingr_codes: string;
  ingr_kor_name: string;
  efficacy_group: string;
}

export type BagParsePipelineOutcome =
  | {
      ok: true;
      payload: {
        drugs: DrugSummaryDto[];
        dailyCount: number;
        totalDays: number;
        mealRelation: string;
        drugDosages: ScannedDrugDosageDto[];
        contraindicationPairs: ContraindicationPairDto[];
        diagnostics: ParseDiagnosticsDto;
        correctionToken?: string;
      };
    }
  | {
      ok: false;
      status: number;
      error: string;
      message: string;
    };

export interface ConsumedQuota {
  key: string;
  store: "d1" | "memory";
}

export interface QuotaConsumeResult {
  allowed: boolean;
  store: "d1" | "memory";
}

export interface RetryCandidateHint {
  rawName: string;
  candidates: string[];
}

export interface MfdsSearchResult {
  items: DrugSummaryDto[];
  failed: boolean;
}

export interface DrugMasterWithDurRow extends DrugMasterRow {
  dur_ingr_codes?: string | null;
  dur_ingr_kor_name?: string | null;
  dur_efficacy_group?: string | null;
}

export interface MfdsPagedFetchResult {
  items: Array<Record<string, unknown>>;
  totalCount: number;
  failed: boolean;
}

export interface ExistingMasterSnap {
  item_name: string;
  stem: string;
  form_cat: string;
  dosage_key: string;
  ingr_name: string;
  drug_class: string;
  pill_image_url: string | null;
  permit_date: string | null;
}
