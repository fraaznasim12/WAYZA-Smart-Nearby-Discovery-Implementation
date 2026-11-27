# AccessMap — Priority 1, Stage 1A: Complete AI Intelligence & Map System Audit

**Document:** `docs/PHASE_1_AI_MAP_AUDIT.md`  
**Audit Date:** 2026-11-11  
**Project:** AccessMap (Wayza Smart Nearby Discovery Implementation)  
**Status:** Audit Complete — Pre-Implementation Baseline  
**Scope:** AI Architecture, Natural Language Retrieval, Multilingual Capabilities, PostGIS Spatial Queries, MapLibre GL Integration, Basemap & Satellite Layers, Baseline Tests.

---

## 1. Existing AI Architecture

The AccessMap AI subsystem is structured as a retrieval-grounded conversational and search assistant running inside the Spring Boot 3.3.5 backend with a React 18 / TypeScript frontend.

```
                    ┌────────────────────────────────────────────────────────┐
                    │               Frontend (React 18 / Vite)               │
                    │   - AiAssistantPage.tsx (Chat, Evidence, Cards)        │
                    │   - ExplorePage.tsx (Natural Language Search Bar)      │
                    │   - PlaceMap.tsx (MapLibre GL Map View)                │
                    └───────────────────────────┬────────────────────────────┘
                                                │ REST API (/api/v1/ai/assistant/*)
                                                ▼
                    ┌────────────────────────────────────────────────────────┐
                    │              AiAssistantController.java                │
                    │   - POST /chat           - POST /search                │
                    │   - GET  /explain-place  - POST /improve-report        │
                    └───────────────────────────┬────────────────────────────┘
                                                │
                                                ▼
                    ┌────────────────────────────────────────────────────────┐
                    │                AiAssistantService.java                 │
                    │   - Input Validation (max 1000 chars)                  │
                    │   - Rate Limiter (20 req/min per IP/token)             │
                    │   - Parameter Extraction (Category, City, Features)    │
                    │   - Grounding & Anti-Hallucination Guards              │
                    └───────────────┬────────────────────────┬───────────────┘
                                    │                        │
                    ┌───────────────▼────────┐      ┌────────▼───────────────┐
                    │  Provider Abstraction  │      │   Database Grounding   │
                    │  - OpenAiCompatible    │      │   - PlaceService       │
                    │  - RuleBasedFallback   │      │   - PlaceRepository    │
                    │    (Active by Default) │      │   - ReportRepository   │
                    └────────────────────────┘      └────────────────────────┘
```

### 1.1 Backend Component Breakdown

1. **`AiConfigProperties.java`** (`com.accessmap.config`):
   - Prefix: `accessmap.ai`.
   - Default provider: `"mock"` (`properties.getProvider()`).
   - Default model: `"gpt-4o-mini"`.
   - Default timeout: `15` seconds; `maxInputChars = 1000`; `maxOutputTokens = 600`; `rateLimitPerMinute = 20`.
   - External API key defaults to empty (`""`). In default development/test modes, external AI is disabled.

2. **`AiClient.java`** (`com.accessmap.ai`):
   - Contract defining `getProviderName()`, `isAvailable()`, and `completeChat(systemPrompt, messages, maxTokens, temperature)`.

3. **`OpenAiCompatibleAiClient.java`** (`com.accessmap.ai`):
   - Generic REST adapter using Spring `RestClient` and JDK `HttpClient`.
   - Calls standard `/chat/completions` endpoint with Bearer auth.
   - Guarded by `isAvailable()`: returns false unless `provider == "openai-compatible"` and non-blank API key exists.

4. **`RuleBasedFallbackAiClient.java`** (`com.accessmap.ai`):
   - Offline, deterministic fallback client. Always available (`isAvailable() == true`).
   - Generates mock JSON for search parameter extraction based on simple string checks.
   - Provides canned static answers for wheelchair, elevator, and general inquiries.

5. **`AiAssistantService.java`** (`com.accessmap.service`):
   - Central coordinator orchestrating natural language search, place profile explanations, report drafting assistance, and chat Q&A.
   - Manages retrieval grounding: queries `placeRepository` and `placeService` before forming responses.
   - Generates provenance citations (`AiEvidenceSourceDto`) and sets reliability tiers (`HIGH_EVIDENCE`, `COMMUNITY_REPORTED`, `STALE_DATA`, `INSUFFICIENT_DATA`).

6. **`AiAssistantController.java`** (`com.accessmap.controller`):
   - Exposes public REST endpoints under `/api/v1/ai/assistant`:
     - `POST /search` → `naturalLanguageSearch`
     - `POST /chat` → `chat`
     - `GET /explain-place/{placeId}` → `explainPlaceProfile`
     - `POST /improve-report` → `improveReport`

---

## 2. Root Cause of Inaccurate and Generic Responses

Our code audit reveals six fundamental architectural bugs and design bottlenecks that explain why AI search produces generic, inaccurate, or fabricated claims:

| Issue | Source File & Line | Mechanism & Impact |
|---|---|---|
| **Hardcoded Fallback Cities** | `RuleBasedFallbackAiClient.java` (L76-80) | Only 5 cities are hardcoded: `patna`, `delhi`, `bangalore`/`bengaluru`, `mumbai`, `jharkhand`. All other Indian cities (including Bhilai, Raipur, Pune, Chennai, Kolkata, Jaipur) evaluate to `city: null`. |
| **Fragile English-Only Regex** | `AiAssistantService.java` (L623-630) | City extraction uses `\bin\s+([A-Z][a-z]+|[a-z]+)\b`. Requires the preposition `"in "` before an ASCII word. Queries like `"search bhilai"`, `"places near bhilai"`, `"bhilai best hangout"`, or `"भिलाई में"` fail completely. |
| **State Filter Completely Ignored** | `AiAssistantService.java` (L648) | `extractSearchParameters()` hardcodes `state: null` when constructing `AiSearchFiltersDto`. Even if the user specifies "Chhattisgarh", the state parameter is discarded. |
| **Keyword Filter Never Extracted** | `AiAssistantService.java` (L579, L648) | `extractedKeyword` is initialized to `null` and never populated. Descriptive qualifiers ("quiet", "family outing", "hangout", "peaceful", "step-free") are completely lost. |
| **Unconstrained Query Fallthrough** | `AiAssistantService.java` (L79-87) | When filters evaluate to null, `placeService.getPlaces(null, null, null, null, [], PageRequest.of(0, 15))` is called. This returns all active database records (the 12 demo places in Mumbai/Delhi) instead of returning zero results or requesting clarification. |
| **Fabricated Discovery Claims** | `AiAssistantService.java` (L305-317) | Search results are unconditionally wrapped in `AiEvidenceSourceDto` with hardcoded `"VERIFIED_DISCOVERY"`, `"INDEPENDENT_AUDIT"`, `"HIGH_EVIDENCE"`, and `"with " + p.features().size() + " audited features."` even when zero features have been audited. |

---

## 3. The Bhilai Search Investigation

### 3.1 Trace of User Query: `"search bhilai, Chhattisgarh best location for hangout"`

1. **Frontend Input**: User submits query on `AiAssistantPage` or `ExplorePage`.
2. **Endpoint Invoked**: `POST /api/v1/ai/assistant/chat` with body `{"message": "search bhilai, Chhattisgarh best location for hangout"}`.
3. **Intent Branching** (`AiAssistantService.java` L295):
   - `query.toLowerCase().contains("search")` evaluates to `true`.
   - Triggers `naturalLanguageSearch(new AiSearchRequest(query, null, null, null))`.
4. **Parameter Extraction** (`AiAssistantService.java` L574-649):
   - Provider is `mock` (no external API key). Fallback extraction runs.
   - Category check: "hangout" is not in `KNOWN_CATEGORIES`. `category = null`.
   - City regex check: `\bin\s+...` does not match because query lacks `"in "`. `city = null`.
   - State check: `state = null` (hardcoded).
   - Features check: No accessibility keywords ("wheelchair", "elevator", "ramp") present. `requiredFeatures = []`.
   - Keyword: `extractedKeyword = null`.
   - Resulting filter DTO: `AiSearchFiltersDto(category=null, city=null, state=null, requiredFeatures=[], extractedKeyword=null)`.
5. **Database Query Execution** (`AiAssistantService.java` L79-87):
   - Calls `placeService.getPlaces(null, null, null, null, [], PageRequest.of(0, 15))`.
   - In `PlaceService.java`, JPA Specification has no filters other than `isActive = true`.
   - Query selects top 15 places from database.
   - The database contains exactly 12 seeded places (10 in Mumbai/Metro City, 2 in New Delhi).
   - All 12 places are returned.
6. **Explanation Generation** (`AiAssistantService.java` L651-663):
   - `count = 12`.
   - Explanation string generated: `"Found 12 venues. All physical access criteria are verified against our Four-State Model."`
7. **Evidence Synthesis** (`AiAssistantService.java` L305-317):
   - Maps first 5 places to `AiEvidenceSourceDto`:
     - `sourceCategory`: `"VERIFIED_DISCOVERY"`
     - `verificationMethod`: `"INDEPENDENT_AUDIT"`
     - `evidenceTier`: `"HIGH_EVIDENCE"`
     - `citation`: `"Discovered through PostGIS spatial index with 25 audited features."`
   - Overall reliability set to `"HIGH_EVIDENCE"`.
8. **Frontend Rendering** (`AiAssistantPage.tsx` L203-348):
   - Displays: `"Found 12 venues. All physical access criteria are verified against our Four-State Model."`
   - Header badge: `"Verifiable Sources (5)"`
   - Rating badge: `"HIGH EVIDENCE"`
   - Source items: `"VERIFIED_DISCOVERY"` • `"Discovered through PostGIS spatial index with 25 audited features."`

### 3.2 Exact Source of Each Claim

| Displayed Claim | Exact Source | Actual Nature / Classification |
|---|---|---|
| **"Found 12 venues"** | `AiAssistantService.java` L653 | Database record count of **unrelated** Mumbai & Delhi seed venues. Zero venues exist in Bhilai. |
| **"Four-State Model"** | `AiAssistantService.java` L661 | Static boilerplate text appended to search explanations. |
| **"Verifiable Sources"** | `AiAssistantPage.tsx` L253 | Static frontend header label for `msg.sources`. |
| **"High Evidence"** | `AiAssistantService.java` L326 | Hardcoded string literal `"HIGH_EVIDENCE"` assigned to search results. |
| **"VERIFIED_DISCOVERY"** | `AiAssistantService.java` L311 | Hardcoded string literal passed as source category. |
| **"25 audited features"** | `AiAssistantService.java` L314 | `p.features().size()` where all 25 features are seeded as `UNKNOWN` in `DataInitializer.java`. Zero are audited. |

### 3.3 Geographic Reality of Bhilai in AccessMap

- In **`IndianLocationService.java`** (L225):
  `new AdminLocation("Bhilai", "Durg", "Chhattisgarh", 21.1938, 81.3509)` exists in the administrative directory with official district and state linkage.
- In **`places` Table**: There are **zero** records located in Bhilai, Durg district, or Chhattisgarh.
- **The Correct System Behavior**:
  The system must recognize "Bhilai" as city, "Chhattisgarh" as state, and resolve coordinates (21.1938, 81.3509). It must query places in Bhilai / Chhattisgarh. Finding 0 records, it must honestly state:
  > *"No verified venues currently recorded in Bhilai, Chhattisgarh. AccessMap never fabricates accessibility data. You can explore nearby cities or contribute the first accessibility audit for Bhilai."*

---

## 4. Database and Evidence Provenance

### 4.1 Seed Data vs. Audited Data vs. Community Data

```
┌───────────────────────────────────────────────────────────────────────────────────┐
│                           Database Entities & Provenance                          │
├─────────────────────┬──────────────────────────┬──────────────────────────────────┤
│ Entity              │ Provenance               │ Integrity Status                 │
├─────────────────────┼──────────────────────────┼──────────────────────────────────┤
│ Place               │ DataInitializer ("dev")  │ 12 realistic synthetic places:   │
│                     │                          │ - 10 in Metro City, Maharashtra  │
│                     │                          │ - 2 in New Delhi, Delhi          │
│                     │                          │ - 0 in any other State/UT        │
├─────────────────────┼──────────────────────────┼──────────────────────────────────┤
│ AccessibilityFeature│ DataInitializer ("dev")  │ 25 features per place.           │
│                     │                          │ All 25 initialized as UNKNOWN.   │
│                     │                          │ None verified in seed state.     │
├─────────────────────┼──────────────────────────┼──────────────────────────────────┤
│ AccessibilityReport │ Community Submissions    │ Stored with status PENDING,      │
│                     │ (V15 Migration)          │ APPROVED, or REJECTED.           │
│                     │                          │ Unverified until admin approves. │
├─────────────────────┼──────────────────────────┼──────────────────────────────────┤
│ ObservationEvidence │ Evidence Media Files     │ Photos uploaded to S3/MinIO.     │
│                     │                          │ Verified via Apache Tika/ImageIO │
└─────────────────────┴──────────────────────────┴──────────────────────────────────┘
```

### 4.2 The Four-State Accessibility Model Integrity

The platform defines four official states (`FeatureStatus.java`):
1. **`AVAILABLE`**: Independently verified accessible facility within freshness threshold (180 days).
2. **`NOT_AVAILABLE`**: Confirmed physical barrier or absence of facility.
3. **`NOT_VERIFIED`**: Community-submitted report or observation awaiting moderator verification, or stale record (>180 days).
4. **`UNKNOWN`**: No official audit or community observation recorded. Rule 8: Missing data must always remain `UNKNOWN`, never assumed accessible or inaccessible.

**Audit Finding:** `AiAssistantService.java` violates Rule 8 during natural language search by labeling `UNKNOWN` features as "audited features" in citations. This must be corrected in Stage 1B.

---

## 5. Multilingual AI Capability Audit

### 5.1 Linguistic Capability Matrix (13 Target Languages)

| Language | Script | Script Detection in Code | Offline Parser Support | LLM Prompt Instructed | Status | Root Cause |
|---|---|---|---|---|---|---|
| **English** | Latin | Partial (ASCII regex) | Low (Exact words only) | Yes | **Partial** | Fails on colloquial phrasing, synonyms, typos |
| **Hindi** | Devanagari | Yes (`\p{IsDevanagari}`) | Minimal (3 keywords: रैंप, प्रवेश, लिफ्ट) | Yes | **Fragile** | Hardcoded canned text; no entity extraction |
| **Hinglish** | Latin | No | None | No | **Unsupported** | Misses English regex (uses "me", "kaha") |
| **Bengali** | Bengali | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Odia** | Odia | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Tamil** | Tamil | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Telugu** | Telugu | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Marathi** | Devanagari | Misidentified as Hindi | None | No | **Incorrect** | Triggers Hindi canned responses |
| **Gujarati** | Gujarati | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Punjabi** | Gurmukhi | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Kannada** | Kannada | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Malayalam** | Malayalam | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |
| **Urdu** | Perso-Arabic | None | None | No | **Unsupported** | No Unicode script pattern or lexicon |

### 5.2 Key Audit Discoveries in Multilingual Processing

1. **Spanish Code Artifact**:
   `AiAssistantService.java` (L57, L262, L268, L392, L409) contains full detection and Spanish responses (`SPANISH_PATTERN = Pattern.compile("\\b(tiene|dónde|accesible|silla|ruedas)...")`). This was implemented during initial scaffolding instead of Indian regional languages.
2. **Entity Name Preservation**:
   When foreign scripts are used, place names (e.g. "AIIMS", "Connaught Place") must be preserved in both native script and canonical English to ensure database lookup succeeds. Current code lacks a transliteration/normalization layer.
3. **Language Detection Gap**:
   Java regex supports standard Unicode script properties (`\p{IsBengali}`, `\p{IsTamil}`, `\p{IsTelugu}`, etc.). Integrating these into an Indic Language Detection utility is zero-dependency and high-performance.

---

## 6. Smart Search and Place Recommendation Audit

### 6.1 Database Attribute Audit (What Searchable Data Actually Exists)

In `Place.java`:
- `name` (String, indexed)
- `description` (TEXT)
- `category` (String, 15 standard categories)
- `address`, `city`, `state`, `postalCode`, `country`
- `geom` (PostGIS Point SRID 4326, GIST indexed)
- `features` (Collection of 25 `AccessibilityFeature` records with status and notes)

### 6.2 Search Query Evaluation Against Descriptive Prompts

| Test Prompt | Current Parser Result | Root Cause of Failure |
|---|---|---|
| *"A peaceful place for a family outing"* | Category: `null`<br>City: `null`<br>Places: Returns all 12 seed places | "peaceful" and "outing" are not categories. Description column is not queried. |
| *"A quiet restaurant with wheelchair access"* | Category: `RESTAURANT`<br>City: `null`<br>Feature: `WHEELCHAIR_ACCESSIBLE_ENTRANCE` | Category and feature match. "Quiet" qualifier is ignored because keywords are not passed. |
| *"A school with step-free entrances"* | Category: `SCHOOL`<br>City: `null`<br>Feature: `STEP_FREE_ENTRANCE` | Successfully parsed, but returns 0 if no schools exist with verified step-free entrance. |
| *"A hospital with accessibility facilities"* | Category: `HOSPITAL`<br>City: `null`<br>Feature: `[]` | Category matched. "Accessibility facilities" is too broad for single feature mapping. |
| *"A similar alternative to a selected venue"* | Not supported | No venue similarity endpoint or cosine/attribute similarity algorithm exists. |
| *"A public place with accessible washrooms"* | Category: `null`<br>City: `null`<br>Feature: `ACCESSIBLE_RESTROOM` | "Public place" is not a mapped category. Returns places from all categories with restroom. |

### 6.3 Missing Search Capabilities

1. **Description Full-Text Search**:
   `PlaceService.java` L80-83 only searches `name` and `address`:
   `cb.or(cb.like(cb.lower(root.get("name")), searchPattern), cb.like(cb.lower(root.get("address")), searchPattern))`
   The `description` field is completely ignored in SQL search predicates!
2. **Category Synonyms & Hangout Mapping**:
   "hangout" → `CAFE`, `RESTAURANT`, `PARK`, `SHOPPING_MALL`.
   "clinic" / "doctor" → `HOSPITAL`, `CLINIC`.
   "college" / "school" / "uni" → `COLLEGE`, `UNIVERSITY`, `SCHOOL`.
   No synonym dictionary or taxonomy expansion exists.
3. **Compound Indian Geographic Extraction**:
   No parser splits `"Bhilai, Chhattisgarh"` into `{city: "Bhilai", state: "Chhattisgarh"}`.

---

## 7. Map Label and Geographic Data Audit

### 7.1 Existing MapLibre Implementation (`PlaceMap.tsx`)

- **Current Style URL**: `import.meta.env.VITE_MAP_STYLE_URL || 'https://demotiles.maplibre.org/style.json'`
- **Tile Architecture**: Vector tiles hosted on MapLibre demo infrastructure.
- **Critical Limitations of `demotiles.maplibre.org`**:
  - Contains only global land boundaries and select international capital cities.
  - Zero street-level data for India.
  - Zero town, city, or district labels for Indian locations (Bhilai, Durg, Raipur, Patna, etc., are invisible).
  - Unsuitable for production or localized navigation.

### 7.2 Administrative Boundary & Label Requirements for Bhilai, Chhattisgarh

When a user searches for or selects Bhilai, Chhattisgarh, the map must clearly display:
1. **City Marker & Label**: Prominent label identifying **Bhilai** at coordinates `(21.1938, 81.3509)`.
2. **District Context**: Identification of **Durg District** (`IndianLocationService` confirms Bhilai is in Durg).
3. **State Context**: Identification of **Chhattisgarh State**.

### 7.3 High-Quality Free / Open Geospatial Tile Providers

To resolve missing labels without paid subscriptions or API keys:

| Provider | Tile URL / Source | Type | Cost / Key | Indian City & Street Labels |
|---|---|---|---|---|
| **OpenStreetMap Standard** | `https://tile.openstreetmap.org/{z}/{x}/{y}.png` | Raster | Free / No Key (requires User-Agent) | Complete, high-density, native Indian language & English labels |
| **Carto Voyager** | `https://basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png` | Raster | Free for non-commercial / open | Clean cartography, prominent city and district labels |
| **MapLibre OpenMapTiles** | Self-hosted or open PMTiles | Vector | Free / No Key | Vector styling with customizable label layers |

---

## 8. Satellite Map Support Audit

### 8.1 ESRI World Imagery Integration

MapLibre GL natively supports raster tile sources in its style specification. We can integrate high-resolution satellite imagery with zero paid credentials using ESRI's public ArcGIS REST tile service:

- **Satellite Raster Tile URL**:
  `https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}`
- **Tile Format**: 256x256 JPEG raster tiles.
- **Zoom Range**: Levels 0 to 19 (street-level building roof resolution across India).
- **Licensing & Usage**: Permitted for public map applications with mandatory attribution.
- **Attribution String**:
  `Tiles © Esri — Source: Esri, i-cubed, USDA, USGS, AEX, GeoEye, Getmapping, Aerogrid, IGN, IGP, UPR-EGP, and the GIS User Community`
- **Cost / API Key**: **Zero cost, no API key required.**

### 8.2 The Label Visibility Problem Over Satellite Imagery

Pure satellite raster tiles have no text labels. Roads, district borders, and city names are unreadable.
**Solution: Hybrid Reference Overlay**
ESRI provides a complementary transparent PNG tile overlay:
- **Reference Overlay URL**:
  `https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}`
- **Layer Stacking in MapLibre**:
  1. Base: `satellite-layer` (ESRI World Imagery raster)
  2. Overlay: `labels-layer` (ESRI World Boundaries and Places raster, transparent PNG)
  3. Markers: MapLibre DOM markers (venue pins, current location radar, selection halo)

### 8.3 Target UI Specification: `STREETS | SATELLITE`

A toggle control positioned at the top-left of the map will allow users to switch styles seamlessly while preserving:
- Map center and zoom level.
- Selected venue highlights and popups.
- Venue markers (HTML DOM markers rendered in container layer above canvas).
- User location radar pulse pin.
- Active search boundary bounding box.

---

## 9. Baseline Verification Results

### 9.1 Frontend Production Build & Automated Tests

- **Command**: `npm.cmd run build` inside `frontend/`
- **Result**: **PASS (Clean)**
  - Modules transformed: `2309`
  - Build time: `8.07s`
  - TypeScript errors: `0`
  - Chunks generated: `dist/assets/index-DfvG3zzT.js` (1641 kB), `three-DGHO3drH.js` (841 kB), `react-BPmtY3Rp.js` (181 kB), `index-DVyVNXrv.css` (183 kB).
- **Frontend Test Suite**: Inspecting `frontend/package.json` confirms no test runner (Jest/Vitest) is currently configured in `scripts`. Test automation is executed through TypeScript type-checking (`tsc -b`) and backend integration suites.

### 9.2 Backend Verification (`.\mvnw.cmd test`)

- **Command**: `.\mvnw.cmd test` inside `backend/`
- **Environment**: OpenJDK 26.0.2.1, Spring Boot 3.3.5, H2GIS in-memory spatial DB.
- **Result**: **BUILD SUCCESS**
  - **Tests run**: `121`
  - **Failures**: `0`
  - **Errors**: `0`
  - **Skipped**: `0`
  - **Total execution time**: `42.094 s`
- **AI Test Suite Status**:
  - `AiAccuracyEvaluationTest`: 5/5 passed (Grounded responses, anti-hallucination, stale audit detection, Hindi template, Spanish template).
  - `AiAssistantIntegrationTest`: 7/7 passed (Natural language search, profile explanation, report improvement, place chat, input length validation, rate limiter, missing venue handling).

---

## 10. Actual Source Files Requiring Modification (Stage 1B)

### Backend Files
1. **`backend/src/main/java/com/accessmap/service/AiAssistantService.java`**:
   - Inject `IndianLocationService`.
   - Implement robust Indian city, district, and state extraction from natural queries.
   - Map category synonyms ("hangout" → `CAFE`, `RESTAURANT`, `PARK`, `SHOPPING_MALL`).
   - Extract descriptive keywords and search `Place.description`.
   - Remove misleading citations (`"audited features"`, `"VERIFIED_DISCOVERY"`) on unverified search results.
   - Provide honest, empathetic responses when 0 venues exist in a queried location.
2. **`backend/src/main/java/com/accessmap/ai/RuleBasedFallbackAiClient.java`**:
   - Remove hardcoded 5-city restriction.
   - Delegate city and state resolution to `IndianLocationService`.
   - Support multilingual script detection across 13 Indian languages.
3. **`backend/src/main/java/com/accessmap/service/PlaceService.java`**:
   - Expand `getPlaces()` JPA Specification to search `Place.description` alongside `name` and `address`.
   - Add state-based and district-based bounding box queries.
4. **`backend/src/main/java/com/accessmap/service/IndianLocationService.java`**:
   - Add reverse lookup helper: `findLocationInText(String query)` returning matched city, district, state, and lat/lng.
5. **`backend/src/test/java/com/accessmap/ai/AiAccuracyEvaluationTest.java`**:
   - Add test cases for Bhilai search, zero-result honest disclosure, Indic language queries, and descriptive keyword matching.

### Frontend Files
1. **`frontend/src/components/map/PlaceMap.tsx`**:
   - Add `STREETS | SATELLITE` style switcher control.
   - Integrate ESRI World Imagery raster tiles and World Boundaries/Places hybrid overlay.
   - Replace `demotiles.maplibre.org` with OpenStreetMap / Carto Voyager raster tiles containing full Indian geographic labels.
   - Add dynamic administrative boundary / label badge when a city or state is active.
2. **`frontend/src/pages/AiAssistantPage.tsx`**:
   - Display honest provenance indicators when a queried city has 0 verified records.
   - Add quick-links to "Explore Map" or "Add Venue" for unrecorded regions.
3. **`frontend/src/pages/ExplorePage.tsx`**:
   - Synchronize AI search results with the Map view and administrative breadcrumbs.

---

## 11. Potential Database Changes

- **Schema Migrations**: **None required.**
  The existing schema (`places`, `accessibility_features`, `accessibility_reports`, PostGIS `geom` column, and spatial GIST indexes) is fully sufficient.
- **Seed Data Enhancement**:
  `DataInitializer.java` should optionally seed sample venues for Bhilai, Chhattisgarh (e.g. Bhilai Steel Plant Civic Center, Maitri Bagh, Durg Railway Station) during local development so that regional searches can demonstrate verified accessibility audits.

---

## 12. Security and Privacy Considerations

1. **Anti-Hallucination Guardrails**:
   AI responses must never state or imply that an unrecorded venue is accessible or inaccessible. Missing data must be explicitly reported as `UNKNOWN` or `INSUFFICIENT_DATA`.
2. **Zero Coordinate / Location Leakage**:
   User GPS coordinates from browser Geolocation API must remain client-side or be transmitted only over HTTPS directly to the spatial proximity endpoint (`POST /nearby`). No location logs or user tracking.
3. **External AI API Key Security**:
   External LLM keys remain strictly in backend environment variables (`AI_API_KEY`). The frontend has zero access to external provider credentials.
4. **Tile Usage Compliance**:
   OpenStreetMap and ESRI tiles must include legitimate User-Agent headers and required attribution notices to prevent IP blocking.

---

## 13. Dependency and External Service Requirements

- **External Paid APIs**: **Zero.**
- **Tile Services**:
  - OpenStreetMap Standard Tiles (`tile.openstreetmap.org`) — Free, open source.
  - Carto Voyager Tiles (`basemaps.cartocdn.com`) — Free for open/dev use.
  - ESRI World Imagery & Hybrid Reference (`server.arcgisonline.com`) — Free public REST service with attribution.
- **Java / Node Dependencies**: No new dependencies needed. Existing MapLibre GL 5.24.0, Spring Boot 3.3.5, Hibernate Spatial, and JTS 1.20.0 cover all requirements.

---

## 14. Recommended Implementation Order (Stage 1B)

```
Step 1: Indian Administrative Query Parser
   └── Implement IndianLocationService.findLocationInText()
   └── Wire into AiAssistantService.extractSearchParameters()

Step 2: Fix Description Search & Category Taxonomy
   └── Extend PlaceService specification to search Place.description
   └── Add synonym expansion for "hangout", "quiet", "outing", etc.

Step 3: Remove Misleading Provenance Claims
   └── Correct AiAssistantService citations to reflect actual UNKNOWN feature states
   └── Implement honest zero-venue disclosure for unrecorded cities

Step 4: Multilingual Support Across 13 Indian Languages
   └── Add Indic Unicode script pattern detector
   └── Support native script, Hinglish transliteration, and English queries

Step 5: Map Upgrade (Labels & Satellite)
   └── Configure OpenStreetMap / Carto Voyager high-detail basemap in PlaceMap.tsx
   └── Implement ESRI Satellite + Hybrid Reference overlay
   └── Add STREETS | SATELLITE toggle control with persistent marker layers

Step 6: Comprehensive Verification & Regression Testing
   └── Run backend tests, frontend build, and live query verification
```

---

## 15. Test Strategy

1. **Unit & Integration Tests**:
   - `testBhilaiSearchReturnsAccurateLocationOrHonestZero()`: Verify Bhilai resolves to Durg, Chhattisgarh with coordinates (21.1938, 81.3509).
   - `testIndicScriptHandling()`: Test Hindi, Bengali, Tamil, Telugu, and Hinglish queries.
   - `testDescriptionSearch()`: Verify "peaceful garden" matches places with "peaceful" in description.
   - `testNoFalseAuditedFeatures()`: Ensure places with `UNKNOWN` features are not reported as "25 audited features".
2. **UI & Map Visual Tests**:
   - Verify Streets view displays Indian city and district labels.
   - Verify Satellite view displays satellite imagery with readable hybrid street/place labels.
   - Verify markers remain clickable and aligned in both map modes.

---

## 16. Existing Problems and Limitations Summary

1. `demotiles.maplibre.org` is completely blank for Indian cities and districts.
2. AI Assistant falsely claims 12 venues exist in Bhilai when those 12 venues are actually in Mumbai and Delhi.
3. Citations claim "25 audited features" and "HIGH_EVIDENCE" for unverified seed data.
4. Category matching only knows 15 exact enum strings and ignores "hangout", "dining", "outing".
5. Multilingual code has Spanish support instead of regional Indian languages.
6. The `description` column in `places` is never queried by search filters.
