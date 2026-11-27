import { Place } from './place';

export interface AiChatMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

export interface AiSearchFilters {
  category?: string | null;
  city?: string | null;
  state?: string | null;
  requiredFeatures?: string[];
  extractedKeyword?: string | null;
  interpretedClues?: string[];
  similarToPlaceId?: string | null;
  similarToPlaceName?: string | null;
}

export interface AiSearchRequest {
  query: string;
  latitude?: number | null;
  longitude?: number | null;
  radiusMeters?: number | null;
}

export interface AiSearchResponse {
  originalQuery: string;
  extractedFilters: AiSearchFilters;
  places: Place[];
  explanation: string;
  totalResults: number;
}

export interface AiChatRequest {
  message: string;
  history?: AiChatMessage[];
  placeId?: string | null;
  latitude?: number | null;
  longitude?: number | null;
  preferredLanguage?: string | null;
  similarToPlaceId?: string | null;
}

export interface AiEvidenceSource {
  placeId: string;
  venueName: string;
  featureType: string;
  status: string;
  verificationDate?: string | null;
  sourceCategory: string;
  evidenceSummary: string;
  reliabilityRating: string;
}

/**
 * Stage 1B.2: Evidence-annotated recommendation for a single place.
 * Wraps PlaceDto with explicit match reasons, feature evidence, and data provenance.
 */
export interface AiPlaceRecommendation {
  placeId: string;
  placeName: string;
  category: string;
  address: string;
  city: string;
  /** Why this place was recommended — grounded in DB fields only. */
  matchReason: string;
  /** Features confirmed AVAILABLE within the last 180 days. */
  confirmedFeatures: string[];
  /** Requested features with UNKNOWN status (no audit data — NOT inaccessible). */
  unknownFeatures: string[];
  /** Features confirmed NOT_AVAILABLE (only shown when user asked). */
  confirmedBarriers: string[];
  /** Features with stale (NOT_VERIFIED) status. */
  staleFeatures: string[];
  /** Data provenance: 'PLATFORM_SEED' | 'IMPORTED' | 'COMMUNITY_REPORT' | 'INDEPENDENT_AUDIT' */
  dataSource: string;
  /** Overall evidence quality: 'HIGH_EVIDENCE' | 'COMMUNITY_REPORTED' | 'PLATFORM_SEED' | 'INSUFFICIENT_DATA' */
  evidenceLevel: string;
  /** Full place for map rendering. */
  place: Place;
  /** Stage 1D: Preferences supported by DB records */
  supportedClues?: string[];
  /** Stage 1D: Preferences with unrecorded status */
  unsupportedClues?: string[];
  /** Stage 1D: Similarity explanation when comparing against a reference venue */
  similarityReason?: string | null;
}

export interface AiChatResponse {
  reply: string;
  placeId?: string | null;
  placeName?: string | null;
  structuredFilters?: AiSearchFilters | null;
  /** Stage 1B.2: Evidence-annotated ranked recommendations (primary display). */
  recommendations?: AiPlaceRecommendation[];
  /** Retained for map marker rendering. */
  matchedPlaces?: Place[];
  sources?: AiEvidenceSource[];
  reliabilityRating?: string;
  suggestedQuestions?: string[];
  modelUsed: string;
  providerUsed: string;
  detectedLanguage?: string | null;
}

export interface AiProfileExplanation {
  placeId: string;
  placeName: string;
  plainEnglishExplanation: string;
  confirmedAvailable: string[];
  confirmedUnavailable: string[];
  unknownFeatures: string[];
  unverifiedObservations: string[];
  lastVerifiedAt?: string | null;
}

export interface AiReportAssistanceRequest {
  draftDescription: string;
  placeId?: string | null;
  featureCode?: string | null;
}

export interface AiReportAssistanceResponse {
  originalDescription: string;
  improvedDescription: string;
  suggestedFeatureCode?: string | null;
  suggestedFeatureName?: string | null;
  missingInformationTips: string[];
  grammarCorrectionsSummary?: string | null;
}

