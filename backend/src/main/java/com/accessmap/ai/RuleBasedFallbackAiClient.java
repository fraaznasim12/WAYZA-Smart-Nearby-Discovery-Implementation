package com.accessmap.ai;

import com.accessmap.dto.ai.AiChatMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Deterministic, offline-safe AI fallback client.
 * Guarantees that AccessMap features (search parameter parsing, report enhancements,
 * and accessibility explanations) function reliably even without an external LLM API key.
 */
@Component
@Slf4j
public class RuleBasedFallbackAiClient implements AiClient {

    @Override
    public String getProviderName() {
        return "rule-based-fallback";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String completeChat(String systemPrompt, List<AiChatMessage> messages, int maxTokens, double temperature) {
        if (messages == null || messages.isEmpty()) {
            return "Hello! I am your AccessMap accessibility assistant. How can I help you find or understand accessible facilities today?";
        }

        String latestUserQuery = messages.stream()
                .filter(m -> "user".equalsIgnoreCase(m.role()))
                .map(AiChatMessage::content)
                .reduce((first, second) -> second)
                .orElse("")
                .trim()
                .toLowerCase();

        // Check if this was a JSON parameter extraction prompt
        if (systemPrompt != null && systemPrompt.contains("JSON") && systemPrompt.contains("category")) {
            return generateMockSearchJson(latestUserQuery);
        }

        // Multilingual conversational fallbacks based on systemPrompt language instruction or detected script
        if (systemPrompt != null && systemPrompt.contains("Respond in Hindi")) {
            return "नमस्ते! मैं आपका AccessMap सुलभता सहायक हूँ। मैं AccessMap के Four-State Verification मॉडल और सत्यापित भौतिक सुलभता रिकॉर्ड के बारे में जानकारी देने में मदद कर सकता हूँ।";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Bengali")) {
            return "নমস্কার! আমি আপনার AccessMap অ্যাক্সেসিবিলিটি সহকারী। যাচাইকৃত স্থান এবং Four-State মডেল সম্পর্কে তথ্য জানতে আমাকে জিজ্ঞাসা করুন।";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Odia")) {
            return "ନମସ୍କାର! ମୁଁ ଆପଣଙ୍କର AccessMap ସହାୟକ। ଯାଞ୍ଚ ହୋଇଥିବା ପ୍ରବେଶିକା ଏବଂ Four-State ମଡେଲ୍ ବିଷୟରେ ଜାଣିବା ପାଇଁ ମୋତେ ପଚାରନ୍ତୁ।";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Tamil")) {
            return "வணக்கம்! நான் உங்கள் AccessMap அணுகல்தன்மை உதவியாளர். சரிபார்க்கப்பட்ட இடங்கள் மற்றும் Four-State அணுகல் மாதிரி பற்றி அறிய என்னை அணுகவும்.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Telugu")) {
            return "నమస్కారం! నేను మీ AccessMap ప్రాప్యత సహాయకుడిని. ధృవీకరించబడిన ప్రదేశాలు మరియు Four-State మోడల్ గురించి తెలుసుకోవడానికి నన్ను అడగండి.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Marathi")) {
            return "नमस्कार! मी आपला AccessMap सुलभता सहाय्यक आहे. पडताळणी केलेल्या ठिकाणांबद्दल आणि Four-State मॉडेलबद्दल माहितीसाठी मला विचारा.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Gujarati")) {
            return "નમસ્તે! હું તમારો AccessMap સુલભતા સહાયક છું. ચકાસાયેલ સ્થળો અને Four-State મોડેલ વિશે જાણવા માટે મને પૂછો.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Punjabi")) {
            return "ਸਤਿ ਸ੍ਰੀ ਅਕਾਲ! ਮੈਂ ਤੁਹਾਡਾ AccessMap ਪਹੁੰਚਯੋਗਤਾ ਸਹਾਇਕ ਹਾਂ। ਪ੍ਰਮਾਣਿਤ ਸਥਾਨਾਂ ਅਤੇ Four-State ਮਾਡਲ ਬਾਰੇ ਜਾਣਕਾਰੀ ਲਈ ਮੈਨੂੰ ਪੁੱਛੋ।";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Kannada")) {
            return "ನಮಸ್ಕಾರ! ನಾನು ನಿಮ್ಮ AccessMap ಪ್ರವೇಶಸಾಧ್ಯತೆಯ ಸಹಾಯಕ. ಪರಿಶೀಲಿಸಿದ ಸ್ಥಳಗಳು ಮತ್ತು Four-State ಮಾದರಿಯ ಬಗ್ಗೆ ತಿಳಿಯಲು ನನ್ನನ್ನು ಕೇಳಿ.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Malayalam")) {
            return "നമസ്കാരം! ഞാൻ നിങ്ങളുടെ AccessMap പ്രവേശനക്ഷമതാ സഹായിയാണ്. പരിശോധിച്ചുറപ്പിച്ച സ്ഥലങ്ങളെയും Four-State മോഡലിനെയും കുറിച്ച് അറിയാൻ എന്നോട് ചോദിക്കുക.";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Urdu")) {
            return "ہیلو! میں آپ کا AccessMap رسائی اسسٹنٹ ہوں۔ تصدیق شدہ مقامات اور فور اسٹیٹ ماڈل کے بارے میں معلومات کے لیے مجھ سے پوچھیں۔";
        }
        if (systemPrompt != null && systemPrompt.contains("Respond in Hinglish")) {
            return "Hello! Main aapka AccessMap accessibility assistant hoon. Verified physical accessibility records aur Four-State Model ke baare me poochne ke liye batayein.";
        }

        // Conversational responses
        if (latestUserQuery.contains("wheelchair") || latestUserQuery.contains("accessible") || latestUserQuery.contains("ramp")) {
            return "Based on AccessMap records, physical accessibility relies on verified features like step-free entrances, entrance ramps, and wide doors. What specific venue or city would you like to explore?";
        }

        if (latestUserQuery.contains("elevator") || latestUserQuery.contains("lift")) {
            return "Elevator availability is tracked under Vertical Access in our four-state verification model. You can search for multi-level buildings with confirmed working elevators in your area.";
        }

        return "I am here to assist you with verified accessibility records on AccessMap. You can ask me to search for venues by city, category, or specific accessibility features!";
    }

    private String generateMockSearchJson(String query) {
        String category = "null";
        String city = "null";
        String requiredFeature = "[]";

        if (query.contains("hospital") || query.contains("clinic") || query.contains("अस्पताल") ||
                query.contains("aspataal") || query.contains("হাসপাতাল") || query.contains("மருத்துவமனை") ||
                query.contains("ఆసుపత్రి") || query.contains("रुग्णालय") || query.contains("ਹਸਪਤਾਲ")) {
            category = "\"HOSPITAL\"";
        } else if (query.contains("college") || query.contains("university") || query.contains("school") ||
                query.contains("कॉलेज") || query.contains("विश्वविद्यालय") || query.contains("স্কুল") || query.contains("பள்ளி")) {
            category = "\"COLLEGE\"";
        } else if (query.contains("restaurant") || query.contains("cafe") || query.contains("food") ||
                query.contains("कैफे") || query.contains("রেস্তোরাঁ") || query.contains("உணவகம்")) {
            category = "\"RESTAURANT\"";
        } else if (query.contains("station") || query.contains("terminal") || query.contains("transit") ||
                query.contains("स्टेशन") || query.contains("মেট্রো")) {
            category = "\"TRANSIT_STATION\"";
        } else if (query.contains("park") || query.contains("garden") || query.contains("पार्क") || query.contains("বাগান")) {
            category = "\"PARK\"";
        }

        if (query.contains("patna")) city = "\"Patna\"";
        else if (query.contains("delhi")) city = "\"New Delhi\"";
        else if (query.contains("bangalore") || query.contains("bengaluru")) city = "\"Bangalore\"";
        else if (query.contains("mumbai") || query.contains("metro city")) city = "\"Metro City\"";
        else if (query.contains("jharkhand")) city = "\"Jharkhand\"";

        if (query.contains("wheelchair") || query.contains("ramp") || query.contains("entrance") || query.contains("step-free")) {
            requiredFeature = "[\"WHEELCHAIR_ACCESSIBLE_ENTRANCE\"]";
        } else if (query.contains("elevator") || query.contains("lift")) {
            requiredFeature = "[\"ELEVATOR_AVAILABILITY\"]";
        } else if (query.contains("washroom") || query.contains("restroom") || query.contains("toilet")) {
            requiredFeature = "[\"ACCESSIBLE_WASHROOM\"]";
        }

        return String.format("{\"category\": %s, \"city\": %s, \"requiredFeatures\": %s}", category, city, requiredFeature);
    }
}

