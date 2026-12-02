import React, { useState, useRef, useEffect } from 'react';
import { Link } from 'react-router-dom';
import {
  Sparkles,
  Send,
  RotateCcw,
  Bot,
  User,
  MapPin,
  ExternalLink,
  AlertCircle,
  HelpCircle,
  ShieldCheck,
  Compass,
  CheckCircle,
  XCircle,
  HelpCircle as UnknownIcon,
  Clock,
  Info,
  Globe,
  Database,
} from 'lucide-react';
import { aiService } from '../services/aiService';
import { AiChatMessage, AiSearchFilters, AiEvidenceSource, AiPlaceRecommendation } from '../types/ai';
import { Place } from '../types/place';

interface MessageUI {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  recommendations?: AiPlaceRecommendation[];
  matchedPlaces?: Place[];
  filters?: AiSearchFilters | null;
  sources?: AiEvidenceSource[];
  reliabilityRating?: string;
  suggestedQuestions?: string[];
  detectedLanguage?: string | null;
  timestamp: string;
}

/** Stage 1C: Supported regional Indian languages & modes */
const SUPPORTED_LANGUAGES = [
  { code: 'auto', name: 'Auto-detect', native: 'स्वतः / Auto' },
  { code: 'en', name: 'English', native: 'English' },
  { code: 'hi', name: 'Hindi', native: 'हिन्दी' },
  { code: 'hinglish', name: 'Hinglish', native: 'Hinglish' },
  { code: 'bn', name: 'Bengali', native: 'বাংলা' },
  { code: 'or', name: 'Odia', native: 'ଓଡ଼ିଆ' },
  { code: 'ta', name: 'Tamil', native: 'தமிழ்' },
  { code: 'te', name: 'Telugu', native: 'తెలుగు' },
  { code: 'mr', name: 'Marathi', native: 'मराठी' },
  { code: 'gu', name: 'Gujarati', native: 'ગુજરાતી' },
  { code: 'pa', name: 'Punjabi', native: 'ਪੰਜਾਬੀ' },
  { code: 'kn', name: 'Kannada', native: 'ಕನ್ನಡ' },
  { code: 'ml', name: 'Malayalam', native: 'മലയാളം' },
  { code: 'ur', name: 'Urdu', native: 'اردو' },
];

/** Evidence level badge configuration */
const EVIDENCE_CONFIG: Record<string, { label: string; className: string }> = {
  HIGH_EVIDENCE:      { label: 'Verified',          className: 'bg-emerald-50 text-emerald-700 border border-emerald-200' },
  COMMUNITY_REPORTED: { label: 'Community Report',  className: 'bg-amber-50 text-amber-700 border border-amber-200' },
  PLATFORM_SEED:      { label: 'Registered',         className: 'bg-slate-100 text-slate-600 border border-slate-200' },
  INSUFFICIENT_DATA:  { label: 'No Audit Data',      className: 'bg-rose-50 text-rose-600 border border-rose-200' },
};

const SOURCE_CONFIG: Record<string, { label: string; className: string }> = {
  INDEPENDENT_AUDIT: { label: 'Independent Audit',  className: 'text-emerald-700' },
  COMMUNITY_REPORT:  { label: 'Community Report',   className: 'text-amber-700' },
  PLATFORM_SEED:     { label: 'Registered (Unaudited)', className: 'text-slate-500' },
  IMPORTED:          { label: 'Imported Data',      className: 'text-blue-600' },
};

/** Renders the evidence quality badge for a recommendation card */
const EvidenceBadge: React.FC<{ level: string }> = ({ level }) => {
  const cfg = EVIDENCE_CONFIG[level] ?? { label: level, className: 'bg-slate-100 text-slate-500 border border-slate-200' };
  return (
    <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full uppercase tracking-wider ${cfg.className}`}>
      {cfg.label}
    </span>
  );
};

/** Renders a small list of feature tags with appropriate icons */
const FeatureList: React.FC<{ items: string[]; icon: React.ReactNode; colorClass: string; label: string }> = ({
  items, icon, colorClass, label,
}) => {
  if (items.length === 0) return null;
  return (
    <div className={`flex flex-wrap gap-1 items-center ${colorClass}`}>
      <span className="shrink-0">{icon}</span>
      <span className="text-[10px] font-semibold uppercase tracking-wide mr-0.5">{label}:</span>
      {items.map((item, i) => (
        <span key={i} className="text-[10px] bg-white/60 border border-current/20 rounded px-1.5 py-0.5">
          {item}
        </span>
      ))}
    </div>
  );
};

/** Full evidence-annotated recommendation card */
const RecommendationCard: React.FC<{
  rec: AiPlaceRecommendation;
  allRecommendations?: AiPlaceRecommendation[];
  onFindSimilar?: (placeId: string, placeName: string) => void;
}> = ({ rec, allRecommendations, onFindSimilar }) => {
  const srcCfg = SOURCE_CONFIG[rec.dataSource] ?? { label: rec.dataSource, className: 'text-slate-500' };

  const exploreUrl = `/explore?placeId=${encodeURIComponent(rec.placeId)}${
    rec.city && rec.city.trim() ? `&city=${encodeURIComponent(rec.city.trim())}` : ''
  }&aiRec=true`;

  const navState = {
    aiRecommendation: rec,
    allRecommendations: allRecommendations ?? [rec],
  };

  return (
    <div className="p-3 bg-slate-50 rounded-xl border border-slate-200 flex flex-col gap-2 hover:bg-slate-100/80 transition-colors">
      {/* Header row */}
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <h4 className="font-bold text-slate-900 text-sm truncate">{rec.placeName}</h4>
          <p className="text-xs text-slate-500 flex items-center gap-1 mt-0.5">
            <MapPin className="w-3 h-3 shrink-0" />
            <span className="truncate">{rec.address}, {rec.city}</span>
          </p>
        </div>
        <div className="flex flex-col items-end gap-1 shrink-0">
          <EvidenceBadge level={rec.evidenceLevel} />
          <span className="inline-block text-[10px] font-semibold bg-teal-100 text-teal-800 px-2 py-0.5 rounded">
            {rec.category?.replace(/_/g, ' ')}
          </span>
        </div>
      </div>

      {/* Stage 1D: Similarity explanation banner if present */}
      {rec.similarityReason && (
        <div className="p-2 rounded-lg bg-teal-50/90 border border-teal-200 text-teal-900 text-[11px] flex items-start gap-1.5">
          <Sparkles className="w-3.5 h-3.5 text-teal-600 shrink-0 mt-0.5" />
          <div>
            <span className="font-bold text-teal-950">Why similar: </span>
            <span>{rec.similarityReason}</span>
          </div>
        </div>
      )}

      {/* Match reason */}
      <p className="text-[11px] text-slate-700 leading-relaxed border-l-2 border-teal-400 pl-2 italic">
        {rec.matchReason}
      </p>

      {/* Feature evidence rows */}
      <div className="flex flex-col gap-1">
        <FeatureList
          items={rec.confirmedFeatures}
          icon={<CheckCircle className="w-3 h-3" />}
          colorClass="text-emerald-700"
          label="Verified available"
        />
        {/* Stage 1D: Supported preferences */}
        <FeatureList
          items={rec.supportedClues ?? []}
          icon={<CheckCircle className="w-3 h-3" />}
          colorClass="text-teal-700"
          label="Preferences supported"
        />
        <FeatureList
          items={rec.staleFeatures}
          icon={<Clock className="w-3 h-3" />}
          colorClass="text-amber-700"
          label="Needs re-verification"
        />
        <FeatureList
          items={rec.confirmedBarriers}
          icon={<XCircle className="w-3 h-3" />}
          colorClass="text-rose-700"
          label="Not available"
        />
        <FeatureList
          items={rec.unknownFeatures}
          icon={<UnknownIcon className="w-3 h-3" />}
          colorClass="text-slate-500"
          label="Unknown (not inaccessible)"
        />
        {/* Stage 1D: Unrecorded clues disclosure */}
        <FeatureList
          items={rec.unsupportedClues ?? []}
          icon={<Info className="w-3 h-3" />}
          colorClass="text-slate-500"
          label="Preferences unrecorded"
        />
      </div>

      {/* Footer: source + similarity action + profile link */}
      <div className="flex items-center justify-between gap-2 pt-1 border-t border-slate-200">
        <span className={`text-[10px] font-medium ${srcCfg.className}`}>
          <Info className="w-3 h-3 inline mr-0.5" />
          {srcCfg.label}
        </span>
        <div className="flex items-center gap-1.5">
          {onFindSimilar && (
            <button
              type="button"
              onClick={() => onFindSimilar(rec.placeId, rec.placeName)}
              className="inline-flex items-center gap-1 text-[11px] font-medium text-teal-700 hover:text-teal-900 hover:bg-teal-50 px-2 py-0.5 rounded-md transition-colors cursor-pointer border border-teal-200"
              title={`Suggest places similar to ${rec.placeName}`}
            >
              <Sparkles className="w-3 h-3 text-teal-600" />
              <span>Find Similar</span>
            </button>
          )}
          <Link
            to={exploreUrl}
            state={navState}
            className="inline-flex items-center gap-1 text-[11px] font-medium text-purple-700 hover:text-purple-900 hover:bg-purple-50 px-2 py-0.5 rounded-md transition-colors cursor-pointer border border-purple-200"
            title={`View ${rec.placeName} on interactive Explore map`}
          >
            <MapPin className="w-3 h-3 text-purple-600" />
            <span>View on Map</span>
          </Link>
          <Link
            to={`/explore?placeId=${rec.placeId}`}
            className="p-1 text-teal-700 hover:text-teal-900 hover:bg-teal-50 rounded-lg transition-colors"
            title="View Venue Profile"
          >
            <ExternalLink className="w-3.5 h-3.5" />
          </Link>
        </div>
      </div>
    </div>
  );
};

const STARTER_PROMPTS = [
  'Find somewhere peaceful to spend time with friends',
  'Suggest a family outing place without stairs',
  'Find places suitable for wheelchair users in Bangalore',
  'Suggest places similar to this restaurant',
  'Explain how the 4-state accessibility model works',
  'What should I look for when auditing an entrance ramp?',
];

export const AiAssistantPage: React.FC = () => {
  const [messages, setMessages] = useState<MessageUI[]>([
    {
      id: 'welcome',
      role: 'assistant',
      content:
        "Hello! I am your AccessMap AI Accessibility Assistant. I can help you find accessible venues across India, explain verified accessibility profiles, or help you draft detailed community reports. How can I assist you today?",
      suggestedQuestions: [
        'Find hospitals with wheelchair access',
        'Places with elevators in Metro City',
        'How do I audit an entrance?',
      ],
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
    },
  ]);

  const [input, setInput] = useState<string>('');
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [selectedLanguage, setSelectedLanguage] = useState<string>('auto');
  const messagesEndRef = useRef<HTMLDivElement>(null);

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    scrollToBottom();
  }, [messages, isLoading]);

  const handleSend = async (textToSend?: string, similarPlaceId?: string) => {
    const query = (textToSend || input).trim();
    if (!query || isLoading) return;

    if (query.length > 1000) {
      setErrorMessage('Input exceeds maximum allowed length of 1000 characters.');
      return;
    }

    setErrorMessage(null);
    setInput('');

    const userMsg: MessageUI = {
      id: 'usr_' + Date.now(),
      role: 'user',
      content: query,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
    };

    setMessages((prev) => [...prev, userMsg]);
    setIsLoading(true);

    try {
      // Build conversation history (excluding introductory message)
      const history: AiChatMessage[] = messages
        .filter((m) => m.id !== 'welcome')
        .map((m) => ({
          role: m.role,
          content: m.content,
        }));

      const response = await aiService.chat({
        message: query,
        history,
        preferredLanguage: selectedLanguage === 'auto' ? null : selectedLanguage,
        similarToPlaceId: similarPlaceId || null,
      });

      const assistantMsg: MessageUI = {
        id: 'ast_' + Date.now(),
        role: 'assistant',
        content: response.reply,
        recommendations: response.recommendations,
        matchedPlaces: response.matchedPlaces,
        filters: response.structuredFilters,
        sources: response.sources,
        reliabilityRating: response.reliabilityRating,
        suggestedQuestions: response.suggestedQuestions,
        detectedLanguage: response.detectedLanguage,
        timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      };

      setMessages((prev) => [...prev, assistantMsg]);
    } catch (err: unknown) {
      const axiosErr = err as {
        response?: { status?: number; data?: { error?: { code?: string; message?: string } } };
      };
      const apiErrCode = axiosErr?.response?.data?.error?.code;
      const apiErrMsg = axiosErr?.response?.data?.error?.message;
      const isAiUnavailable =
        axiosErr?.response?.status === 503 || apiErrCode === 'AI_UNAVAILABLE';

      const friendlyMessage = isAiUnavailable
        ? apiErrMsg ||
          'The AI Assistant is currently offline until a live AI provider is configured. You can still search and filter verified venues on the Explore page.'
        : apiErrMsg || (err instanceof Error ? err.message : 'Unable to complete AI request.');

      setErrorMessage(friendlyMessage);
      setMessages((prev) => [
        ...prev,
        {
          id: 'err_' + Date.now(),
          role: 'assistant',
          content: isAiUnavailable
            ? friendlyMessage
            : "I encountered a problem processing your request. If this is a natural language search, you can also explore places directly on the Explore page.",
          timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
        },
      ]);
    } finally {
      setIsLoading(false);
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  const handleFindSimilar = (placeId: string, placeName: string) => {
    handleSend(`Suggest places similar to ${placeName}`, placeId);
  };

  const handleClearHistory = () => {
    setMessages([
      {
        id: 'welcome',
        role: 'assistant',
        content: "Chat cleared. What accessibility information can I look up for you?",
        suggestedQuestions: [
          'Find hospitals with wheelchair access',
          'Places with elevators in Metro City',
        ],
        timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      },
    ]);
    setErrorMessage(null);
  };

  return (
    <div className="min-h-screen bg-slate-50 flex flex-col">
      {/* Top Header */}
      <header className="bg-white border-b border-slate-200 px-4 py-4 sm:px-6 lg:px-8 shrink-0">
        <div className="max-w-4xl mx-auto flex items-center justify-between">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-xl bg-teal-600 text-white flex items-center justify-center shadow-md shadow-teal-600/20">
              <Sparkles className="w-5 h-5" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-lg font-bold text-slate-900 leading-tight">AI Accessibility Assistant</h1>
                <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-teal-50 text-teal-700 border border-teal-200">
                  Grounded in DB Records
                </span>
              </div>
              <p className="text-xs text-slate-500">
                Discover accessible locations, interpret verified profiles, and refine reports.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            {/* Stage 1C: Regional Language Selector */}
            <div className="flex items-center gap-1.5 bg-slate-100 px-2.5 py-1.5 rounded-xl border border-slate-200">
              <Globe className="w-3.5 h-3.5 text-slate-500 shrink-0" />
              <select
                value={selectedLanguage}
                onChange={(e) => setSelectedLanguage(e.target.value)}
                className="bg-transparent text-slate-700 font-medium text-xs focus:outline-hidden cursor-pointer pr-1"
                aria-label="Select AI Response Language"
              >
                {SUPPORTED_LANGUAGES.map((l) => (
                  <option key={l.code} value={l.code}>
                    {l.name} ({l.native})
                  </option>
                ))}
              </select>
            </div>

            <Link
              to="/explore"
              className="hidden sm:flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-semibold text-slate-700 hover:bg-slate-100 border border-slate-200 transition-colors"
            >
              <Compass className="w-3.5 h-3.5 text-teal-600" />
              <span>Explore Map</span>
            </Link>

            <button
              type="button"
              onClick={handleClearHistory}
              title="Clear conversation"
              className="p-2 text-slate-500 hover:text-slate-800 hover:bg-slate-100 rounded-xl transition-colors cursor-pointer"
            >
              <RotateCcw className="w-4 h-4" />
            </button>
          </div>
        </div>
      </header>

      {/* Main Conversation Container */}
      <main className="flex-1 max-w-4xl w-full mx-auto px-4 py-6 sm:px-6 flex flex-col justify-between overflow-hidden">
        {/* Messages Scroll Area */}
        <div className="flex-1 overflow-y-auto space-y-4 pr-1 pb-4">
          {messages.map((msg) => (
            <div
              key={msg.id}
              className={`flex gap-3 ${msg.role === 'user' ? 'justify-end' : 'justify-start'}`}
            >
              {msg.role === 'assistant' && (
                <div className="w-8 h-8 rounded-xl bg-teal-50 border border-teal-200 text-teal-700 flex items-center justify-center shrink-0 mt-0.5">
                  <Bot className="w-4 h-4" />
                </div>
              )}

              <div
                className={`max-w-[85%] sm:max-w-[75%] rounded-2xl p-4 text-sm leading-relaxed ${
                  msg.role === 'user'
                    ? 'bg-teal-600 text-white shadow-xs'
                    : 'bg-white text-slate-800 border border-slate-200 shadow-xs'
                }`}
              >
                <div
                  className={`whitespace-pre-wrap ${msg.detectedLanguage === 'ur' ? 'text-right' : ''}`}
                  dir={msg.detectedLanguage === 'ur' ? 'rtl' : 'ltr'}
                >
                  {msg.content}
                </div>

                {/* Stage 1B.3: Honest Data Notice when information is unrecorded or missing */}
                {msg.role === 'assistant' && msg.reliabilityRating === 'INSUFFICIENT_DATA' && (!msg.matchedPlaces || msg.matchedPlaces.length === 0) && (!msg.recommendations || msg.recommendations.length === 0) && (
                  <div className="mt-3 p-2.5 rounded-xl bg-amber-50/70 border border-amber-200/80 text-xs text-amber-900 flex items-start gap-2">
                    <Info className="w-4 h-4 text-amber-600 shrink-0 mt-0.5" />
                    <div className="space-y-0.5">
                      <p className="font-semibold text-amber-950 text-[11px]">AccessMap Data Notice</p>
                      <p className="text-amber-800 leading-relaxed text-[10px]">
                        Physical accessibility details are strictly database-grounded and never guessed or assumed. If information is unrecorded in our database, community audits and visitor observations help build verified records for all.
                      </p>
                    </div>
                  </div>
                )}

                {/* Filter tags if search parameters were extracted */}
                {msg.filters && (msg.filters.category || msg.filters.city || (msg.filters.requiredFeatures && msg.filters.requiredFeatures.length > 0) || (msg.filters.interpretedClues && msg.filters.interpretedClues.length > 0) || msg.filters.similarToPlaceName) && (
                  <div className="mt-3 pt-3 border-t border-slate-100 flex flex-wrap gap-1.5">
                    {msg.filters.similarToPlaceName && (
                      <span className="text-[11px] font-semibold bg-teal-50 text-teal-800 border border-teal-200 px-2 py-0.5 rounded-md flex items-center gap-1">
                        <Sparkles className="w-3 h-3 text-teal-600" />
                        Similar to: {msg.filters.similarToPlaceName}
                      </span>
                    )}
                    {msg.filters.category && (
                      <span className="text-[11px] font-semibold bg-slate-100 text-slate-700 px-2 py-0.5 rounded-md">
                        Category: {msg.filters.category}
                      </span>
                    )}
                    {msg.filters.city && (
                      <span className="text-[11px] font-semibold bg-slate-100 text-slate-700 px-2 py-0.5 rounded-md">
                        City: {msg.filters.city}
                      </span>
                    )}
                    {msg.filters.interpretedClues?.map((clue) => (
                      <span key={clue} className="text-[11px] font-semibold bg-indigo-50 text-indigo-700 border border-indigo-200 px-2 py-0.5 rounded-md flex items-center gap-1">
                        <Sparkles className="w-3 h-3 text-indigo-500" />
                        {clue.replace(/_/g, ' ')}
                      </span>
                    ))}
                    {msg.filters.requiredFeatures?.map((f) => (
                      <span key={f} className="text-[11px] font-semibold bg-teal-50 text-teal-800 border border-teal-200 px-2 py-0.5 rounded-md">
                        {f.replace(/_/g, ' ')}
                      </span>
                    ))}
                  </div>
                )}

                {/* Stage 1B.2: Evidence-annotated ranked recommendation cards */}
                {msg.recommendations && msg.recommendations.length > 0 && (
                  <div className="mt-4 space-y-2.5">
                    <div className="flex items-center justify-between gap-2 mb-1">
                      <p className="text-xs font-bold text-slate-700 uppercase tracking-wider flex items-center gap-1.5">
                        <ShieldCheck className="w-3.5 h-3.5 text-teal-600" />
                        <span>AccessMap Recommendations ({msg.recommendations.length})</span>
                      </p>
                      {msg.reliabilityRating && (
                        <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full uppercase tracking-wider ${
                          msg.reliabilityRating === 'HIGH_EVIDENCE'
                            ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                            : msg.reliabilityRating === 'COMMUNITY_REPORTED'
                            ? 'bg-amber-50 text-amber-700 border border-amber-200'
                            : 'bg-slate-100 text-slate-600 border border-slate-200'
                        }`}>
                          {msg.reliabilityRating.replace(/_/g, ' ')}
                        </span>
                      )}
                    </div>
                    <div className="grid grid-cols-1 gap-2.5">
                      {msg.recommendations.map((rec) => (
                        <RecommendationCard
                          key={rec.placeId}
                          rec={rec}
                          allRecommendations={msg.recommendations}
                          onFindSimilar={handleFindSimilar}
                        />
                      ))}
                    </div>
                  </div>
                )}

                {/* Fallback: plain place cards if no recommendations (backward compat) */}
                {(!msg.recommendations || msg.recommendations.length === 0) &&
                  msg.matchedPlaces && msg.matchedPlaces.length > 0 && (
                  <div className="mt-4 space-y-2.5">
                    <p className="text-xs font-bold text-slate-700 uppercase tracking-wider flex items-center gap-1">
                      <ShieldCheck className="w-3.5 h-3.5 text-teal-600" />
                      <span>Verified AccessMap Locations ({msg.matchedPlaces.length})</span>
                    </p>
                    <div className="grid grid-cols-1 gap-2.5">
                      {msg.matchedPlaces.map((place) => (
                        <div
                          key={place.id}
                          className="p-3 bg-slate-50 rounded-xl border border-slate-200 flex items-start justify-between gap-3 hover:bg-slate-100/80 transition-colors"
                        >
                          <div className="min-w-0">
                            <h4 className="font-bold text-slate-900 text-sm truncate">{place.name}</h4>
                            <p className="text-xs text-slate-600 flex items-center gap-1 mt-0.5">
                              <MapPin className="w-3 h-3 text-slate-400 shrink-0" />
                              <span className="truncate">{place.address}, {place.city}</span>
                            </p>
                            <span className="inline-block mt-1 text-[10px] font-semibold bg-teal-100 text-teal-800 px-2 py-0.5 rounded">
                              {place.category}
                            </span>
                          </div>
                          <Link
                            to={`/explore?placeId=${place.id}`}
                            className="p-1.5 text-teal-700 hover:text-teal-900 hover:bg-teal-50 rounded-lg transition-colors shrink-0"
                            title="View Venue Profile"
                          >
                            <ExternalLink className="w-4 h-4" />
                          </Link>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {/* Venue Records — Database citations for transparency, not verification claims */}
                {msg.sources && msg.sources.length > 0 && (
                  <div className="mt-4 pt-3 border-t border-slate-100">
                    <div className="flex items-center justify-between gap-2 mb-2">
                      <p className="text-xs font-bold text-slate-700 uppercase tracking-wider flex items-center gap-1.5">
                        <Database className="w-3.5 h-3.5 text-slate-500" />
                        <span>Venue Records ({msg.sources.length})</span>
                      </p>
                    </div>
                    <div className="space-y-2">
                      {msg.sources.map((src, i) => (
                        <div key={i} className="p-2.5 rounded-xl bg-slate-50 border border-slate-200/80 text-xs text-slate-700 flex flex-col gap-1">
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-bold text-[#101C36] truncate">{src.venueName}</span>
                            <span className={`px-1.5 py-0.5 rounded text-[10px] font-bold ${
                              src.status === 'AVAILABLE' ? 'bg-emerald-100 text-emerald-800' :
                              src.status === 'NOT_AVAILABLE' ? 'bg-rose-100 text-rose-800' :
                              'bg-slate-200 text-slate-700'
                            }`}>
                              {src.status}
                            </span>
                          </div>
                          <p className="text-[11px] text-slate-600">{src.evidenceSummary}</p>
                          <div className="flex items-center gap-2 text-[10px] text-slate-500 pt-0.5">
                            <span className="capitalize">{src.sourceCategory.replace(/_/g, ' ').toLowerCase()}</span>
                            {(src.status === 'AVAILABLE' || src.status === 'NOT_AVAILABLE') && src.verificationDate ? (
                              <span>• Verified: {new Date(src.verificationDate).toLocaleDateString()}</span>
                            ) : (
                              <span className="italic">• Unaudited</span>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {/* Suggested Questions */}
                {msg.suggestedQuestions && msg.suggestedQuestions.length > 0 && (
                  <div className="mt-3 pt-3 border-t border-slate-100 flex flex-wrap gap-1.5">
                    {msg.suggestedQuestions.map((q, idx) => (
                      <button
                        key={idx}
                        type="button"
                        onClick={() => handleSend(q)}
                        className="text-xs text-teal-700 bg-teal-50/80 hover:bg-teal-100 px-2.5 py-1 rounded-lg border border-teal-200/80 font-medium transition-colors cursor-pointer text-left"
                      >
                        {q}
                      </button>
                    ))}
                  </div>
                )}

                <div className={`text-[10px] mt-1.5 flex items-center justify-between ${msg.role === 'user' ? 'text-teal-100' : 'text-slate-400'}`}>
                  <span>{msg.timestamp}</span>
                  {msg.role === 'assistant' && msg.detectedLanguage && (
                    <span className="text-[10px] font-semibold px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 border border-slate-200">
                      {SUPPORTED_LANGUAGES.find((l) => l.code === msg.detectedLanguage)?.native || msg.detectedLanguage}
                    </span>
                  )}
                </div>
              </div>

              {msg.role === 'user' && (
                <div className="w-8 h-8 rounded-xl bg-slate-800 text-white flex items-center justify-center shrink-0 mt-0.5 font-bold text-xs">
                  <User className="w-4 h-4" />
                </div>
              )}
            </div>
          ))}

          {/* Loading Indicator */}
          {isLoading && (
            <div className="flex gap-3 justify-start">
              <div className="w-8 h-8 rounded-xl bg-teal-50 border border-teal-200 text-teal-700 flex items-center justify-center shrink-0">
                <Bot className="w-4 h-4" />
              </div>
              <div className="bg-white rounded-2xl p-4 border border-slate-200 shadow-xs flex items-center gap-2 text-slate-500 text-xs">
                <div className="w-4 h-4 border-2 border-teal-600 border-t-transparent rounded-full animate-spin" />
                <span>Checking verified accessibility database records...</span>
              </div>
            </div>
          )}

          <div ref={messagesEndRef} />
        </div>

        {/* Suggested Starters (shown when only welcome message exists) */}
        {messages.length === 1 && (
          <div className="mb-4">
            <p className="text-xs font-bold text-slate-600 uppercase tracking-wider mb-2 flex items-center gap-1">
              <HelpCircle className="w-3.5 h-3.5 text-teal-600" />
              <span>Suggested Queries</span>
            </p>
            <div className="flex flex-wrap gap-2">
              {STARTER_PROMPTS.map((prompt, idx) => (
                <button
                  key={idx}
                  type="button"
                  onClick={() => handleSend(prompt)}
                  className="text-xs text-slate-700 bg-white hover:bg-teal-50 hover:text-teal-800 px-3 py-1.5 rounded-xl border border-slate-200 font-medium transition-all shadow-2xs cursor-pointer text-left"
                >
                  {prompt}
                </button>
              ))}
            </div>
          </div>
        )}

        {/* Error Alert */}
        {errorMessage && (
          <div className="mb-3 p-3 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-xs flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0 text-rose-600" />
            <span>{errorMessage}</span>
          </div>
        )}

        {/* Input Bar */}
        <div className="bg-white rounded-2xl p-2.5 border border-slate-200 shadow-sm flex items-end gap-2 focus-within:ring-2 focus-within:ring-teal-500 focus-within:border-teal-500 transition-all">
          <textarea
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder="Ask about accessibility, search for venues, or ask how to file a report... (Press Enter to send)"
            rows={2}
            maxLength={1000}
            className="flex-1 resize-none bg-transparent text-sm text-slate-900 placeholder:text-slate-400 focus:outline-hidden p-1.5"
          />

          <div className="flex flex-col items-end gap-1 shrink-0">
            <span className="text-[10px] text-slate-600 font-mono">
              {input.length}/1000
            </span>
            <button
              type="button"
              onClick={() => handleSend()}
              disabled={!input.trim() || isLoading}
              className="p-2.5 bg-teal-600 hover:bg-teal-700 text-white rounded-xl disabled:opacity-40 disabled:cursor-not-allowed transition-colors cursor-pointer shadow-xs"
              aria-label="Send message"
            >
              <Send className="w-4 h-4" />
            </button>
          </div>
        </div>
      </main>
    </div>
  );
};

export default AiAssistantPage;
