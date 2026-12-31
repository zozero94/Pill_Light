import { DurableObject } from "cloudflare:workers";
import { extractPrescriptionWithGemini } from "./gemini-ocr";
import type { GeminiOcrTier, RetryCandidateHint, WorkerEnv } from "./types";
import type { GeminiExtractedPrescription } from "./verifier";
import { GEMINI_TOTAL_BUDGET_MS } from "./worker-config";

export class GeminiRegionProxy extends DurableObject<WorkerEnv> {
  async extractBag(
    cleanBase64: string,
    mimeType: string,
    tier: GeminiOcrTier = "fast",
    budgetMs: number = GEMINI_TOTAL_BUDGET_MS,
    retryFocusNames?: string[],
    retryCandidateHints?: RetryCandidateHint[],
  ): Promise<{ model: string; result: GeminiExtractedPrescription } | null> {
    const outcome = await extractPrescriptionWithGemini(
      this.env.GEMINI_API_KEY,
      cleanBase64,
      mimeType,
      tier,
      budgetMs,
      retryFocusNames,
      retryCandidateHints,
    );
    return outcome.extracted;
  }
}
