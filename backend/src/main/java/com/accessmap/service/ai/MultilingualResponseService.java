package com.accessmap.service.ai;

import com.accessmap.entity.FeatureStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * Stage 1C: Localized Response and Explanation Service for AccessMap.
 * Generates natural, grounded, culturally respectful responses across all 13 supported language modes:
 * Hindi, Bengali, Odia, Tamil, Telugu, Marathi, Gujarati, Punjabi,
 * Kannada, Malayalam, Urdu, English, and Hinglish.
 *
 * <p>CRITICAL PRINCIPLES:
 * 1. Place names, addresses, and official identifiers are preserved verbatim.
 * 2. Missing data is never assumed accessible or inaccessible.
 * 3. Verified, unverified, and community-submitted evidence tiers are strictly distinguished.
 */
@Service
public class MultilingualResponseService {

    /**
     * Reply when query asks about a venue not recorded in AccessMap database.
     */
    public String getUnrecordedPlaceReply(SupportedLanguage lang, String venueName) {
        String name = venueName != null ? "\"" + venueName + "\"" : "this venue";
        return switch (lang) {
            case HINDI -> String.format("मुझे AccessMap रिकॉर्ड में %s के लिए सत्यापित व्हीलचेयर या भौतिक पहुँच जानकारी नहीं मिली है। AccessMap में सुलभता सुविधाओं का कभी अनुमान नहीं लगाया जाता है। आप उपलब्ध सामुदायिक रिपोर्ट देख सकते हैं या जाने पर एक सुलभता अवलोकन सबमिट कर सकते हैं।", name);
            case BENGALI -> String.format("AccessMap রেকর্ডে %s-এর জন্য কোনো যাচাইকৃত হুইলচেয়ার বা শারীরিক অ্যাক্সেসিবিলিটি তথ্য পাওয়া যায়নি। AccessMap-এ অ্যাক্সেসিবিলিটি সুবিধা কখনোই অনুমান করা হয় না। আপনি কমিউনিটি রিপোর্ট দেখতে পারেন বা পরিদর্শনের পর একটি পর্যবেক্ষণ জমা দিতে পারেন।", name);
            case ODIA -> String.format("AccessMap ରେକର୍ଡରେ %s ପାଇଁ ଯାଞ୍ଚ ହୋଇଥିବା ହ୍ୱିଲଚେୟାର କିମ୍ବା ଶାରୀରିକ ପ୍ରବେଶିକା ସୂଚନା ମିଳିନାହିଁ। AccessMap ରେ ସୁବିଧାଗୁଡ଼ିକ କେବେ ବି ଅନୁମାନ କରାଯାଏ ନାହିଁ। ଆପଣ କମ୍ୟୁନିଟି ରିପୋର୍ଟ ଦେଖିପାରିବେ କିମ୍ବା ନୂତନ ନିରୀକ୍ଷଣ ଦାଖଲ କରିପାରିବେ।", name);
            case TAMIL -> String.format("AccessMap பதிவுகளில் %s தொடர்பான சரிபார்க்கப்பட்ட சக்கர நாற்காலி அணுகல் தகவல் எதுவும் கிடைக்கவில்லை. AccessMap-ல் அணுகல்தன்மை வசதிகள் ஒருபோதும் யூகிக்கப்படுவதில்லை. நீங்கள் சமூக அறிக்கைகளைக் காணலாம் அல்லது உங்கள் வருகைக்குப் பிறகு புதிய பதிவைச் சமர்ப்பிக்கலாம்.", name);
            case TELUGU -> String.format("AccessMap రికార్డులలో %s కోసం ధృవీకరించబడిన వీల్ చైర్ లేదా భౌతిక ప్రాప్యత సమాచారం అందుబాటులో లేదు. AccessMap లో సౌకర్యాలను ఎప్పుడూ ఊహించరు. మీరు కమ్యూనిటీ నివేదికలను పరిశీలించవచ్చు లేదా నూతన నివేదికను సమర్పించవచ్చు.", name);
            case MARATHI -> String.format("मला AccessMap रेकॉर्डमध्ये %s साठी पडताळणी केलेली व्हीलचेअर किंवा भौतिक सुलभता माहिती आढळली नाही. AccessMap मध्ये सुलभतेचा कधीही अंदाज बांधला जात नाही. आपण समुदाय अहवाल तपासू शकता किंवा प्रत्यक्ष भेटीनंतर नोंद सबमिट करू शकता.", name);
            case GUJARATI -> String.format("મને AccessMap રેકોર્ડ્સમાં %s માટે ચકાસાયેલ વ્હીલચેર અથવા ભૌતિક સુલભતાની માહિતી મળી નથી. AccessMap માં સુલભતા સુવિધાઓનો ક્યારેય અંદાજ લગાવવામાં આવતો નથી. તમે કોમ્યુનિટી રિપોર્ટ્સ ચકાસી શકો છો અથવા મુલાકાત પછી નવી નોંધ સબમિટ કરી શકો છો.", name);
            case PUNJABI -> String.format("ਮੈਨੂੰ AccessMap ਰਿਕਾਰਡਾਂ ਵਿੱਚ %s ਲਈ ਪ੍ਰਮਾਣਿਤ ਵ੍ਹੀਲਚੇਅਰ ਜਾਂ ਭੌਤਿਕ ਪਹੁੰਚਯੋਗਤਾ ਜਾਣਕਾਰੀ ਨਹੀਂ ਮਿਲੀ। AccessMap ਵਿੱਚ ਪਹੁੰਚਯੋਗਤਾ ਸਹੂਲਤਾਂ ਦਾ ਕਦੇ ਵੀ ਅੰਦਾਜ਼ਾ ਨਹੀਂ ਲਗਾਇਆ ਜਾਂਦਾ। ਤੁਸੀਂ ਕਮਿਊਨਿਟੀ ਰਿਪੋਰਟਾਂ ਦੇਖ ਸਕਦੇ ਹੋ ਜਾਂ ਫੇਰੀ ਤੋਂ ਬਾਅਦ ਜਾਣਕਾਰੀ ਦਰਜ ਕਰ ਸਕਦੇ ਹੋ।", name);
            case KANNADA -> String.format("AccessMap ದಾಖಲೆಗಳಲ್ಲಿ %s ಗಾಗಿ ಪರಿಶೀಲಿಸಲಾದ ಗಾಲಿಕುರ್ಚಿ ಅಥವಾ ಭೌತಿಕ ಪ್ರವೇಶಸಾಧ್ಯತೆಯ ಮಾಹಿತಿ ಕಂಡುಬಂದಿಲ್ಲ. AccessMap ನಲ್ಲಿ ಸೌಲಭ್ಯಗಳನ್ನು ಎಂದಿಗೂ ಊಹಿಸುವುದಿಲ್ಲ. ನೀವು ಸಮುದಾಯ ವರದಿಗಳನ್ನು ಪರಿಶೀಲಿಸಬಹುದು ಅಥವಾ ಭೇಟಿಯ ನಂತರ ವರದಿ ಸಲ್ಲಿಸಬಹುದು.", name);
            case MALAYALAM -> String.format("AccessMap രേഖകളിൽ %s സംബന്ധിച്ച പരിശോധിച്ചുറപ്പിച്ച വീൽചെയർ പ്രവേശന വിവരങ്ങൾ ലഭ്യമല്ല. AccessMap-ൽ പ്രവേശനക്ഷമത ഒരിക്കലും ഊഹിച്ചെടുക്കാറില്ല. നിങ്ങൾക്ക് കമ്മ്യൂണിറ്റി റിപ്പോർട്ടുകൾ പരിശോധിക്കുകയോ പുതിയ വിവരങ്ങൾ സമർപ്പിക്കുകയോ ചെയ്യാം.", name);
            case URDU -> String.format("مجھے AccessMap ریکارڈز میں %s کے لیے تصدیق شدہ وہیل چیئر یا جسمانی رسائی کی معلومات نہیں ملی ہیں۔ AccessMap میں رسائی کی سہولیات کا کبھی اندازہ نہیں لگایا جاتا۔ آپ کمیونٹی رپورٹس دیکھ سکتے ہیں یا ملاحظے کے بعد معلومات جمع کرا سکتے ہیں۔", name);
            case HINGLISH -> String.format("AccessMap records me %s ke liye verified wheelchair ya physical accessibility information available nahi hai. AccessMap me accessibility features ka kabhi andaza ya guess nahi lagaya jata. Aap community reports check kar sakte hain ya visit karne ke baad observation submit kar sakte hain.", name);
            default -> String.format("I don't have verified accessibility information for %s in AccessMap records yet. In AccessMap, accessibility features are never assumed, guessed, or fabricated. You can view available community reports or submit a verified accessibility observation once you visit.", name);
        };
    }

    /**
     * Clarifying response when the query is ambiguous, pronoun-based, or lacks venue context.
     */
    public String getAmbiguousQueryReply(SupportedLanguage lang, boolean isNearMe) {
        if (isNearMe) {
            return switch (lang) {
                case HINDI -> "अपने आस-पास सुलभ स्थान खोजने के लिए, कृपया अपने शहर का नाम साझा करें या अपने डिवाइस पर लोकेशन सक्षम करें (उदाहरण: 'नई दिल्ली में अस्पताल' या 'बेंगलुरु में कैफे')।";
                case BENGALI -> "আপনার কাছাকাছি অ্যাক্সেসযোগ্য স্থান খুঁজতে, দয়া করে আপনার শহরের নাম উল্লেখ করুন বা লোকেশন অন করুন (যেমন: 'কলকাতায় হাসপাতাল' বা 'বেঙ্গালুরুতে ক্যাফে')।";
                case ODIA -> "ଆପଣଙ୍କ ନିକଟରେ ଉପଲବ୍ଧ ସୁବିଧାଜନକ ସ୍ଥାନ ଖୋଜିବା ପାଇଁ, ଦୟାକରି ଆପଣଙ୍କ ସହରର ନାମ ଦିଅନ୍ତୁ କିମ୍ବା ଡିଭାଇସ୍ ଲୋକେସନ୍ ଅନ୍ କରନ୍ତୁ (ଉଦାହରଣ: 'ଭୁବନେଶ୍ୱରରେ ହସ୍ପିଟାଲ')।";
                case TAMIL -> "உங்கள் அருகிலுள்ள அணுகக்கூடிய இடங்களைக் கண்டறிய, தயவுசெய்து உங்கள் நகரத்தின் பெயரைப் பகிரவும் அல்லது இருப்பிட அனுமதியை இயக்கவும் (எ.கா.: 'சென்னையில் உள்ள மருத்துவமனைகள்')।";
                case TELUGU -> "మీ సమీపంలోని ప్రాప్యత గల ప్రదేశాలను కనుగొనడానికి, దయచేసి మీ నగర పేరును తెలియజేయండి లేదా లొకేషన్ ఆన్ చేయండి (ఉదాహరణ: 'హైదరాబాద్ లో ఆసుపత్రులు')।";
                case MARATHI -> "आपल्या जवळील सुलभ ठिकाणे शोधण्यासाठी, कृपया आपल्या शहराचे नाव सांगा किंवा डिव्हाइस लोकेशन चालू करा (उदाहरण: 'पुण्यातील रुग्णालये' किंवा 'मुंबईतील कॅफे')।";
                case GUJARATI -> "તમારી નજીકના સુલભ સ્થળો શોધવા માટે, કૃપા કરીને તમારા શહેરનું નામ જણાવો અથવા લોકેશન ચાલુ કરો (ઉદાહરણ: 'અમદાવાદમાં હોસ્પિટલ')।";
                case PUNJABI -> "ਆਪਣੇ ਨੇੜਲੇ ਪਹੁੰਚਯੋਗ ਸਥਾਨ ਲੱਭਣ ਲਈ, ਕਿਰਪਾ ਕਰਕੇ ਆਪਣੇ ਸ਼ਹਿਰ ਦਾ ਨਾਮ ਦੱਸੋ ਜਾਂ ਡਿਵਾਈਸ ਲੋਕੇਸ਼ਨ ਚਾਲੂ ਕਰੋ (ਉਦਾਹਰਣ: 'ਅੰਮ੍ਰਿਤਸਰ ਵਿੱਚ ਹਸਪਤਾਲ')।";
                case KANNADA -> "ನಿಮ್ಮ ಹತ್ತಿರದ ಪ್ರವೇಶಿಸಬಹುದಾದ ಸ್ಥಳಗಳನ್ನು ಹುಡುಕಲು, ದಯವಿಟ್ಟು ನಿಮ್ಮ ನಗರದ ಹೆಸರನ್ನು ಹಂಚಿಕೊಳ್ಳಿ ಅಥವಾ ಲೊಕೇಶನ್ ಆನ್ ಮಾಡಿ (ಉದಾಹರಣೆ: 'ಬೆಂಗಳೂರಿನಲ್ಲಿ ಆಸ್ಪತ್ರೆಗಳು')।";
                case MALAYALAM -> "നിങ്ങളുടെ അടുത്തുള്ള പ്രവേശനക്ഷമമായ സ്ഥലങ്ങൾ കണ്ടെത്താൻ, ദയവായി നിങ്ങളുടെ നഗരത്തിന്റെ പേര് നൽകുക അല്ലെങ്കിൽ ലൊക്കേഷൻ ഓൺ ചെയ്യുക (ഉദാഹരണം: 'കൊച്ചിയിലെ ആശുപത്രികൾ')।";
                case URDU -> "اپنے قریب قابل رسائی مقامات تلاش کرنے کے لیے، براہ کرم اپنے شہر کا نام بتائیں یا ڈیوائس لوکیشن آن کریں (مثلاً: 'نئی دہلی میں ہسپتال')۔";
                case HINGLISH -> "Apne paas ke accessible places dhoondhne ke liye, kripya apna city name batayein ya device location enable karein (for example: 'Find hospitals in New Delhi' ya 'Cafes in Bengaluru').";
                default -> "To discover accessible places near you, please share your city name or enable location access on your device (for example: 'Find hospitals in New Delhi' or 'Cafes in Bengaluru').";
            };
        } else {
            return switch (lang) {
                case HINDI -> "आप किस स्थान की जाँच करना चाहते हैं? कृपया स्थान का नाम बताएं (जैसे: 'क्या AIIMS New Delhi में रैंप है?'), या सुलभ स्थान खोजने के लिए शहर निर्दिष्ट करें।";
                case BENGALI -> "আপনি কোন স্থানের তথ্য জানতে চান? দয়া করে স্থানের নাম উল্লেখ করুন (যেমন: 'AIIMS New Delhi-তে কি র‍্যাম্প আছে?'), অথবা নির্দিষ্ট শহরের নাম জানান।";
                case ODIA -> "ଆପଣ କେଉଁ ସ୍ଥାନ ବିଷୟରେ ଜାଣିବାକୁ ଚାହାଁନ୍ତି? ଦୟାକରି ସ୍ଥାନର ନାମ ଦିଅନ୍ତୁ (ଯେପରି: 'AIIMS New Delhi ରେ ରାମ୍ପ ଅଛି କି?'), କିମ୍ବା ସହର ଉଲ୍ଲେଖ କରନ୍ତୁ।";
                case TAMIL -> "எந்த இடத்தைப் பற்றி அறிய விரும்புகிறீர்கள்? தயவுசெய்து இடத்தின் பெயரைக் குறிப்பிடவும் (எ.கா.: 'AIIMS New Delhi-ல் சாய்வுதளம் உள்ளதா?'), அல்லது நகரத்தைக் குறிப்பிடவும்।";
                case TELUGU -> "మీరు ఏ ప్రదేశాన్ని తనిఖీ చేయాలనుకుంటున్నారు? దయచేసి ప్రదేశం పేరును పేర్కొనండి (ఉదాహరణ: 'AIIMS New Delhi లో ర్యాంప్ ఉందా?'), లేదా నగర పేరును తెలపండి।";
                case MARATHI -> "तुम्हाला कोणत्या ठिकाणाची माहिती हवी आहे? कृपया ठिकाणाचे नाव सांगा (उदा.: 'AIIMS New Delhi मध्ये रॅम्प आहे का?'), किंवा शहराचा उल्लेख करा।";
                case GUJARATI -> "તમે કયા સ્થળની તપાસ કરવા માંગો છો? કૃપા કરીને સ્થળનું નામ જણાવો (દા.ત.: 'શું AIIMS New Delhi માં રેમ્પ છે?'), અથવા શહેર સ્પષ્ટ કરો।";
                case PUNJABI -> "ਤੁਸੀਂ ਕਿਸ ਸਥਾਨ ਬਾਰੇ ਪਤਾ ਕਰਨਾ ਚਾਹੁੰਦੇ ਹੋ? ਕਿਰਪਾ ਕਰਕੇ ਸਥਾਨ ਦਾ ਨਾਮ ਦੱਸੋ (ਜਿਵੇਂ: 'ਕੀ AIIMS New Delhi ਵਿੱਚ ਰੈਂਪ ਹੈ?'), ਜਾਂ ਸ਼ਹਿਰ ਦਾ ਨਾਮ ਲਿਖੋ।";
                case KANNADA -> "ನೀವು ಯಾವ ಸ್ಥಳವನ್ನು ಪರಿಶೀಲಿಸಲು ಬಯಸುತ್ತೀರಿ? ದಯವಿಟ್ಟು ಸ್ಥಳದ ಹೆಸರನ್ನು ತಿಳಿಸಿ (ಉದಾಹರಣೆಗೆ: 'AIIMS New Delhi ನಲ್ಲಿ ಇಳಿಜಾರು ಇದೆಯೇ?'), ಅಥವಾ ನಗರವನ್ನು ಸೂಚಿಸಿ।";
                case MALAYALAM -> "ഏത് സ്ഥലത്തെക്കുറിച്ചാണ് അറിയേണ്ടത്? ദയവായി സ്ഥലത്തിന്റെ പേര് നൽകുക (ഉദാഹരണം: 'AIIMS New Delhi-ൽ റാംപ് സൗകര്യമുണ്ടോ?'), അല്ലെങ്കിൽ നഗരം വ്യക്തമാക്കുക।";
                case URDU -> "آپ کس مقام کے بارے میں جاننا چاہتے ہیں؟ براہ کرم مقام کا نام بتائیں (مثلاً: 'کیا AIIMS New Delhi میں ریمپ موجود ہے؟')، یا شہر کا نام منتخب کریں۔";
                case HINGLISH -> "Aap kis venue ki accessibility check karna chahte hain? Kripya place ka naam batayein (for example: 'Does AIIMS New Delhi have a ramp?'), ya search karne ke liye city batayein.";
                default -> "Which venue would you like to check? Please provide the name of the place (for example: 'Does AIIMS New Delhi have a ramp?'), or specify a city to search for accessible locations (for example: 'Find cafes with wheelchair access in Mumbai').";
            };
        }
    }

    /**
     * Honest explanation when user asks about untracked operating hours or timings.
     */
    public String getUntrackedHoursReply(SupportedLanguage lang, String venueName, String phone) {
        String contact = (phone != null && !phone.isBlank()) ? " (" + phone + ")" : "";
        return switch (lang) {
            case HINDI -> String.format("%s के खुलने और बंद होने का समय AccessMap के भौतिक सुलभता रिकॉर्ड में ट्रैक नहीं किया जाता है। कृपया वर्तमान समय के लिए स्थान की आधिकारिक वेबसाइट देखें या उनसे सीधे संपर्क करें%s।", venueName, contact);
            case BENGALI -> String.format("%s-এর খোলার সময়সূচী AccessMap-এর অ্যাক্সেসিবিলিটি রেকর্ডে সংরক্ষণ করা হয় না। বর্তমান সময়ের জন্য দয়া করে প্রতিষ্ঠানের অফিসিয়াল ওয়েবসাইট দেখুন বা সরাসরি যোগাযোগ করুন%s।", venueName, contact);
            case ODIA -> String.format("%s ର ଖୋଲିବା ଏବଂ ବନ୍ଦ ହେବାର ସମୟ AccessMap ରେକର୍ଡରେ ଟ୍ରାକ୍ କରାଯାଏ ନାହିଁ। ଦୟାକରି ସେମାନଙ୍କ ଅଫିସିଆଲ୍ ୱେବସାଇଟ୍ ଯାଞ୍ଚ କରନ୍ତୁ କିମ୍ବା ସିଧାସଳଖ ଯୋଗାଯୋଗ କରନ୍ତୁ%s।", venueName, contact);
            case TAMIL -> String.format("%s-ன் திறக்கும் மற்றும் மூடும் நேரம் AccessMap பதிவுகளில் கண்காணிக்கப்படுவதில்லை. தற்போதைய நேர விவரங்களுக்கு அவர்களின் அதிகாரப்பூர்வ வலைத்தளத்தைப் பார்க்கவும் அல்லது நேரடியாகத் தொடர்பு கொள்ளவும்%s.", venueName, contact);
            case TELUGU -> String.format("%s తెరిచే మరియు మూసివేసే సమయాలు AccessMap రికార్డులలో నమోదు చేయబడవు. ప్రస్తుత వేళల కోసం దయచేసి వారి అధికారిక వెబ్‌సైట్‌ను చూడండి లేదా సంప్రదించండి%s.", venueName, contact);
            case MARATHI -> String.format("%s च्या कामकाजाची वेळ AccessMap सुलभता नोंदींमध्ये ठेवली जात नाही. वेळेच्या माहितीसाठी कृपया त्यांच्या अधिकृत संकेतस्थळाला भेट द्या किंवा थेट संपर्क साधा%s.", venueName, contact);
            case GUJARATI -> String.format("%s ના ખુલવા અને બંધ થવાના સમય AccessMap રેકોર્ડ્સમાં ટ્રેક કરવામાં આવતા નથી. વર્તમાન સમય માટે કૃપા કરીને તેમની સત્તાવાર વેબસાઇટ તપાસો અથવા સીધો સંપર્ક કરો%s.", venueName, contact);
            case PUNJABI -> String.format("%s ਦੇ ਖੁੱਲ੍ਹਣ ਦਾ ਸਮਾਂ AccessMap ਰਿਕਾਰਡਾਂ ਵਿੱਚ ਦਰਜ ਨਹੀਂ ਕੀਤਾ ਜਾਂਦਾ। ਮੌਜੂਦਾ ਸਮੇਂ ਲਈ ਕਿਰਪਾ ਕਰਕੇ ਉਹਨਾਂ ਦੀ ਅਧਿਕਾਰਤ ਵੈੱਬਸਾਈਟ ਦੇਖੋ ਜਾਂ ਸੰਪਰਕ ਕਰੋ%s।", venueName, contact);
            case KANNADA -> String.format("%s ನ ತೆರೆಯುವ ಸಮಯವನ್ನು AccessMap ದಾಖಲೆಗಳಲ್ಲಿ ಟ್ರ್ಯಾಕ್ ಮಾಡಲಾಗುವುದಿಲ್ಲ. ದಯವಿಟ್ಟು ಅವರ ಅಧಿಕೃತ ವೆಬ್‌ಸೈಟ್ ಪರಿಶೀಲಿಸಿ ಅಥವಾ ನೇರವಾಗಿ ಸಂಪರ್ಕಿಸಿ%s.", venueName, contact);
            case MALAYALAM -> String.format("%s-ന്റെ പ്രവർത്തന സമയം AccessMap രേഖകളിൽ ഉൾപ്പെടുത്തിയിട്ടില്ല. നിലവിലെ സമയവിവരങ്ങൾക്കായി അവരുടെ ഔദ്യോഗിക വെബ്സൈറ്റ് സന്ദർശിക്കുകയോ ബന്ധപ്പെടുകയോ ചെയ്യുക%s.", venueName, contact);
            case URDU -> String.format("%s کے اوقات کار AccessMap کے رسائی کے ریکارڈز میں شامل نہیں ہیں۔ براہ کرم موجودہ اوقات کے لیے ان کی آفیشل ویب سائٹ دیکھیں یا رابطہ کریں%s۔", venueName, contact);
            case HINGLISH -> String.format("%s ke operating hours aur timings AccessMap ke physical accessibility records me track nahi kiye jaate. Current timings ke liye kripya unki official website check karein ya direct contact karein%s.", venueName, contact);
            default -> String.format("Opening hours and operating schedules for %s are not recorded in the AccessMap database. AccessMap specializes strictly in verified physical accessibility infrastructure (such as ramps, elevators, and step-free access).%s",
                    venueName, (contact.isBlank() ? "" : " You can contact the venue at" + contact + " to verify operating hours."));
        };
    }

    /**
     * Honest explanation when user asks about untracked ticket pricing or admission fees.
     */
    public String getUntrackedPricingReply(SupportedLanguage lang, String venueName) {
        return switch (lang) {
            case HINDI -> String.format("%s के लिए टिकट की कीमतें या प्रवेश शुल्क AccessMap में ट्रैक नहीं किए जाते हैं। AccessMap केवल भौतिक सुलभता पर ध्यान केंद्रित करता है। कृपया शुल्क और रियायत नीतियों के लिए स्थान की वेबसाइट देखें।", venueName);
            case BENGALI -> String.format("%s-এর জন্য টিকিটের মূল্য বা প্রবেশ ফি AccessMap-এ ট্র্যাক করা হয় না। AccessMap শুধুমাত্র শারীরিক অ্যাক্সেসিবিলিটি নিশ্চিত করে। অনুগ্রহ করে ফি সংক্রান্ত তথ্যের জন্য প্রতিষ্ঠানের ওয়েবসাইট দেখুন।", venueName);
            case ODIA -> String.format("%s ପାଇଁ ଟିକେଟ୍ ମୂଲ୍ୟ କିମ୍ବା ପ୍ରବେଶ ଶୁଳ୍କ AccessMap ରେ ଟ୍ରାକ୍ କରାଯାଏ ନାହିଁ। AccessMap କେବଳ ଶାରୀରିକ ସୁବିଧା ଉପରେ ଧ୍ୟାନ ଦିଏ। ଦୟାକରି ଶୁଳ୍କ ବିବରଣୀ ପାଇଁ ୱେବସାଇଟ୍ ଦେଖନ୍ତୁ।", venueName);
            case TAMIL -> String.format("%s-க்கான நுழைவுக் கட்டணம் AccessMap-ல் கண்காணிக்கப்படுவதில்லை. AccessMap உடல் ரீதியான அணுகல்தன்மையை மட்டுமே பதிவு செய்கிறது. கட்டண விவரங்களுக்கு அவர்களின் வலைத்தளத்தைப் பார்க்கவும்.", venueName);
            case TELUGU -> String.format("%s టికెట్ ధరలు లేదా ప్రవేశ రుసుములు AccessMap లో ట్రాక్ చేయబడవు. AccessMap కేవలం భౌతిక ప్రాప్యతపై మాత్రమే దృష్టి పెడుతుంది. దయచేసి రుసుము వివరాల కోసం వారి వెబ్‌సైట్‌ను చూడండి.", venueName);
            case MARATHI -> String.format("%s साठी तिकिटाचे दर किंवा प्रवेश शुल्क AccessMap मध्ये नोंदवले जात नाही. AccessMap केवळ भौतिक सुलभतेवर लक्ष केंद्रित करते. कृपया शुल्काच्या माहितीसाठी संकेतस्थळ तपासा.", venueName);
            case GUJARATI -> String.format("%s માટે ટિકિટના દર અથવા પ્રવેશ ફી AccessMap માં ટ્રેક કરવામાં આવતી નથી. AccessMap માત્ર ભૌતિક સુલભતા પર ધ્યાન કેન્દ્રિત કરે છે. કૃપા કરીને ફી માટે તેમની વેબસાઇટ જુઓ.", venueName);
            case PUNJABI -> String.format("%s ਲਈ ਟਿਕਟਾਂ ਦੀ ਕੀਮਤ ਜਾਂ ਐਂਟਰੀ ਫੀਸ AccessMap ਵਿੱਚ ਦਰਜ ਨਹੀਂ ਕੀਤੀ ਜਾਂਦੀ। ਫੀਸ ਦੇ ਵੇਰਵਿਆਂ ਲਈ ਕਿਰਪਾ ਕਰਕੇ ਉਹਨਾਂ ਦੀ ਵੈੱਬਸਾਈਟ ਦੇਖੋ।", venueName);
            case KANNADA -> String.format("%s ಪ್ರವೇಶ ಶುಲ್ಕ ಅಥವಾ ಟಿಕೆಟ್ ದರಗಳನ್ನು AccessMap ನಲ್ಲಿ ಟ್ರ್ಯಾಕ್ ಮಾಡಲಾಗುವುದಿಲ್ಲ. ದಯವಿಟ್ಟು ಶುಲ್ಕದ ವಿವರಗಳಿಗಾಗಿ ಅವರ ವೆಬ್‌ಸೈಟ್ ಪರಿಶೀಲಿಸಿ.", venueName);
            case MALAYALAM -> String.format("%s-ന്റെ പ്രവേശന ഫീസ് AccessMap രേഖകളിൽ ലഭ്യമല്ല. AccessMap ഭൗതിക പ്രവേശനക്ഷമത മാത്രമാണ് രേഖപ്പെടുത്തുന്നത്. ഫീസ് വിവരങ്ങൾക്കായി അവരുടെ വെബ്സൈറ്റ് കാണുക.", venueName);
            case URDU -> String.format("%s کے لیے ٹکٹ کی قیمتیں یا داخلہ فیس AccessMap میں درج نہیں کی جاتیں۔ فیس کی تفصیلات کے لیے براہ کرم متعلقہ ویب سائٹ دیکھیں۔", venueName);
            case HINGLISH -> String.format("%s ke ticket pricing aur entry fees AccessMap me track nahi hote. AccessMap strictly physical accessibility par focus karta hai. Fees aur concession policies ke liye venue ki official website check karein.", venueName);
            default -> String.format("Ticket pricing and admission costs are not tracked in AccessMap accessibility records for %s. AccessMap focuses strictly on physical accessibility infrastructure. Please consult the venue's official website for current fees and concession policies.", venueName);
        };
    }

    /**
     * Localized explanation of a specific feature's status (AVAILABLE, NOT_AVAILABLE, UNKNOWN).
     */
    public String getFeatureStatusReply(SupportedLanguage lang, String venueName, String featureDisplayName, FeatureStatus status) {
        if (status == FeatureStatus.AVAILABLE) {
            return switch (lang) {
                case HINDI -> String.format("%s पर %s सत्यापित रिकॉर्ड में उपलब्ध (AVAILABLE) दर्ज है।", venueName, featureDisplayName);
                case BENGALI -> String.format("%s-এ %s যাচাইকৃত রেকর্ডে উপলব্ধ (AVAILABLE) হিসেবে সংরক্ষিত আছে।", venueName, featureDisplayName);
                case ODIA -> String.format("%s ରେ %s ଯାଞ୍ଚ ରେକର୍ଡ ଅନୁଯାୟୀ ଉପଲବ୍ଧ (AVAILABLE) ଅଛି।", venueName, featureDisplayName);
                case TAMIL -> String.format("%s-ல் %s சரிபார்க்கப்பட்ட பதிவுகளின்படி பயன்பாட்டில் உள்ளது (AVAILABLE).", venueName, featureDisplayName);
                case TELUGU -> String.format("%s లో %s ధృవీకరించబడిన రికార్డుల ప్రకారం అందుబాటులో ఉంది (AVAILABLE).", venueName, featureDisplayName);
                case MARATHI -> String.format("%s येथे %s पडताळणी केलेल्या नोंदीनुसार उपलब्ध (AVAILABLE) आहे.", venueName, featureDisplayName);
                case GUJARATI -> String.format("%s પર %s ચકાસાયેલ રેકોર્ડ મુજબ ઉપલબ્ધ (AVAILABLE) છે.", venueName, featureDisplayName);
                case PUNJABI -> String.format("%s ਵਿਖੇ %s ਪ੍ਰਮਾਣਿਤ ਰਿਕਾਰਡ ਅਨੁਸਾਰ ਉਪਲਬਧ (AVAILABLE) ਹੈ।", venueName, featureDisplayName);
                case KANNADA -> String.format("%s ನಲ್ಲಿ %s ಪರಿಶೀಲಿಸಿದ ದಾಖಲೆಗಳ ಪ್ರಕಾರ ಲಭ್ಯವಿದೆ (AVAILABLE).", venueName, featureDisplayName);
                case MALAYALAM -> String.format("%s-ൽ %s പരിശോധിച്ചുറപ്പിച്ച രേഖകൾ പ്രകാരം ലഭ്യമാണ് (AVAILABLE).", venueName, featureDisplayName);
                case URDU -> String.format("%s میں %s تصدیق شدہ ریکارڈ کے مطابق دستیاب (AVAILABLE) ہے۔", venueName, featureDisplayName);
                case HINGLISH -> String.format("%s par %s verified records me AVAILABLE darj hai.", venueName, featureDisplayName);
                default -> String.format("%s at %s is recorded as AVAILABLE in verified records.", featureDisplayName, venueName);
            };
        } else if (status == FeatureStatus.NOT_AVAILABLE) {
            return switch (lang) {
                case HINDI -> String.format("%s पर %s अनुपलब्ध (NOT AVAILABLE) दर्ज है (पुष्ट भौतिक बाधा)।", venueName, featureDisplayName);
                case BENGALI -> String.format("%s-এ %s অনুপলব্ধ (NOT AVAILABLE) হিসেবে চিহ্নিত (নিশ্চিত শারীরিক বাধা)।", venueName, featureDisplayName);
                case ODIA -> String.format("%s ରେ %s ଉପଲବ୍ଧ ନାହିଁ (NOT AVAILABLE) ବୋଲି ନିଶ୍ଚିତ ହୋଇଛି (ଶାରୀରିକ ବାଧା)।", venueName, featureDisplayName);
                case TAMIL -> String.format("%s-ல் %s வசதி இல்லை எனப் பதிவாகியுள்ளது (NOT AVAILABLE - உறுதிப்படுத்தப்பட்ட தடை).", venueName, featureDisplayName);
                case TELUGU -> String.format("%s లో %s అందుబాటులో లేదు (NOT AVAILABLE) అని నమోదు చేయబడింది (భౌతిక అడ్డంకి).", venueName, featureDisplayName);
                case MARATHI -> String.format("%s येथे %s उपलब्ध नाही (NOT AVAILABLE) अशी नोंद आहे (पुष्टी केलेला भौतिक अडथळा).", venueName, featureDisplayName);
                case GUJARATI -> String.format("%s પર %s ઉપલબ્ધ નથી (NOT AVAILABLE) તરીકે નોંધાયેલ છે (ભૌતિક અવરોધ).", venueName, featureDisplayName);
                case PUNJABI -> String.format("%s ਵਿਖੇ %s ਉਪਲਬਧ ਨਹੀਂ (NOT AVAILABLE) ਵਜੋਂ ਦਰਜ ਹੈ (ਪੁਸ਼ਟੀ ਕੀਤੀ ਰੁਕਾਵਟ)।", venueName, featureDisplayName);
                case KANNADA -> String.format("%s ನಲ್ಲಿ %s ಲಭ್ಯವಿಲ್ಲ (NOT AVAILABLE) ಎಂದು ದಾಖಲಿಸಲಾಗಿದೆ (ದೃಢಪಟ್ಟ ಅಡಚಣೆ).", venueName, featureDisplayName);
                case MALAYALAM -> String.format("%s-ൽ %s ലഭ്യമല്ല (NOT AVAILABLE) എന്ന് രേഖപ്പെടുത്തിയിരിക്കുന്നു (സ്ഥിരീകരിച്ച തടസ്സം).", venueName, featureDisplayName);
                case URDU -> String.format("%s میں %s دستیاب نہیں (NOT AVAILABLE) درج ہے (تصدیق شدہ جسمانی رکاوٹ)۔", venueName, featureDisplayName);
                case HINGLISH -> String.format("%s par %s NOT AVAILABLE darj hai (confirmed physical barrier).", venueName, featureDisplayName);
                default -> String.format("%s at %s is recorded as NOT AVAILABLE (confirmed physical barrier).", featureDisplayName, venueName);
            };
        } else {
            // UNKNOWN - Stage 1B.3 Honest Disclosure Principle
            return switch (lang) {
                case HINDI -> String.format("%s के लिए %s का डेटा अभी ऑडिट नहीं किया गया है। AccessMap में यह अज्ञात (unknown) है — इसका अर्थ यह नहीं है कि यह अनुपलब्ध या दुर्गम है। इसकी पुष्टि के लिए समुदाय ऑडिट की आवश्यकता है।", venueName, featureDisplayName);
                case BENGALI -> String.format("%s-এর জন্য %s সংক্রান্ত তথ্য এখনও অডিট করা হয়নি। AccessMap-এ এটি অজানা (unknown) — এর মানে এই নয় যে এটি অনুপলব্ধ। তথ্য যাচাইয়ের জন্য কমিউনিটি অডিট প্রয়োজন।", venueName, featureDisplayName);
                case ODIA -> String.format("%s ପାଇଁ %s ର ତଥ୍ୟ ଏପର୍ଯ୍ୟନ୍ତ ଯାଞ୍ଚ ହୋଇନାହିଁ। AccessMap ରେ ଏହା ଅଜ୍ଞାତ (unknown) — ଏହାର ଅର୍ଥ ଏହା ଅନୁପଲବ୍ଧ ନୁହେଁ। ଏହା ନିଶ୍ଚିତ କରିବାକୁ ଅଡିଟ୍ ଆବଶ୍ୟକ।", venueName, featureDisplayName);
                case TAMIL -> String.format("%s-க்கான %s விவரங்கள் இன்னும் தணிக்கை செய்யப்படவில்லை. AccessMap-ல் இது அறியப்படாதது (unknown) — இதன் பொருள் இது கிடைக்கவில்லை என்பதல்ல. உறுதிப்படுத்த தணிக்கை தேவை.", venueName, featureDisplayName);
                case TELUGU -> String.format("%s కోసం %s డేటా ఇంకా ఆడిట్ చేయబడలేదు. AccessMap లో ఇది తెలియదు (unknown) — దీని అర్థం ఇది అందుబాటులో లేదని కాదు. నిర్ధారణకు కమ్యూనిటీ ఆడిట్ అవసరం.", venueName, featureDisplayName);
                case MARATHI -> String.format("%s साठी %s माहितीचे अद्याप ऑडिट झालेले नाही. AccessMap मध्ये ही नोंद अज्ञात (unknown) आहे — याचा अर्थ ही सुविधा अनुपलब्ध आहे असा होत नाही. पुष्टीसाठी समुदाय ऑडिट आवश्यक आहे.", venueName, featureDisplayName);
                case GUJARATI -> String.format("%s માટે %s ડેટાનું હજી ઓડિટ કરવામાં આવ્યું નથી. AccessMap માં આ અજ્ઞાત (unknown) છે — તેનો અર્થ એવો નથી કે તે ઉપલબ્ધ નથી. ચકાસણી માટે ઓડિટ જરૂરી છે.", venueName, featureDisplayName);
                case PUNJABI -> String.format("%s ਲਈ %s ਦਾ ਡਾਟਾ ਅਜੇ ਆਡਿਟ ਨਹੀਂ ਕੀਤਾ ਗਿਆ। AccessMap ਵਿੱਚ ਇਹ ਅਣਜਾਣ (unknown) ਹੈ — ਇਸਦਾ ਮਤਲਬ ਇਹ ਨਹੀਂ ਕਿ ਇਹ ਉਪਲਬਧ ਨਹੀਂ ਹੈ। ਪੁਸ਼ਟੀ ਲਈ ਆਡਿਟ ਲੋੜੀਂਦਾ ਹੈ।", venueName, featureDisplayName);
                case KANNADA -> String.format("%s ಗಾಗಿ %s ಡೇಟಾವನ್ನು ಇನ್ನೂ ಆಡಿಟ್ ಮಾಡಲಾಗಿಲ್ಲ. AccessMap ನಲ್ಲಿ ಇದು ತಿಳಿದಿಲ್ಲ (unknown) — ಇದರರ್ಥ ಸೌಲಭ್ಯ ಲಭ್ಯವಿಲ್ಲ ಎಂದಲ್ಲ. ಖಚಿತಪಡಿಸಿಕೊಳ್ಳಲು ಆಡಿಟ್ ಅಗತ್ಯವಿದೆ.", venueName, featureDisplayName);
                case MALAYALAM -> String.format("%s-ന്റെ %s സംബന്ധിച്ച വിവരങ്ങൾ ഇതുവരെ ഓഡിറ്റ് ചെയ്തിട്ടില്ല. AccessMap-ൽ ഇത് അജ്ഞാതമാണ് (unknown) — ഇതിനർത്ഥം ഇത് ലഭ്യമല്ല എന്നല്ല. സ്ഥിരീകരണത്തിനായി ഓഡിറ്റ് ആവശ്യമാണ്.", venueName, featureDisplayName);
                case URDU -> String.format("%s کے لیے %s کا ڈیٹا ابھی آڈٹ نہیں ہوا ہے۔ AccessMap میں یہ نامعلوم (unknown) ہے — اس کا مطلب یہ نہیں کہ یہ دستیاب نہیں ہے۔ تصدیق کے لیے آڈٹ درکار ہے۔", venueName, featureDisplayName);
                case HINGLISH -> String.format("%s ke liye %s ka data abhi audit nahi hua hai. AccessMap me ye unrecorded (unknown) hai — iska matlab ye nahi hai ki ye available nahi hai. Isko confirm karne ke liye community audit ki zaroorat hai.", venueName, featureDisplayName);
                default -> String.format("%s facility data has not been audited yet for %s. In AccessMap, this is unrecorded (unknown) — it does not mean it is unavailable or inaccessible. A verified community audit is needed to confirm this facility.", featureDisplayName, venueName);
            };
        }
    }

    /**
     * Stale audit disclosure notice (> 180 days).
     */
    public String getStaleDataNotice(SupportedLanguage lang, LocalDate verifiedDate) {
        return switch (lang) {
            case HINDI -> String.format("\n\nसूचना: इस स्थान का अंतिम सत्यापन %s को हुआ था (>180 दिन पहले) और यह समुदाय द्वारा पुनः सत्यापन के योग्य है।", verifiedDate);
            case BENGALI -> String.format("\n\nবিজ্ঞপ্তি: এই স্থানটি সর্বশেষ %s তারিখে যাচাই করা হয়েছিল (>১৮০ দিন আগে) এবং পুনরায় যাচাই করা প্রয়োজন।", verifiedDate);
            case ODIA -> String.format("\n\nସୂଚନା: ଏହି ସ୍ଥାନର ଶେଷ ଯାଞ୍ଚ %s ରେ ହୋଇଥିଲା (>୧୮୦ ଦିନ ପୂର୍ବେ) ଏବଂ ଏହାର ପୁନଃ ଯାଞ୍ଚ ଆବଶ୍ୟକ।", verifiedDate);
            case TAMIL -> String.format("\n\nஅறிவிப்பு: இந்த இடம் கடைசியாக %s அன்று சரிபார்க்கப்பட்டது (>180 நாட்களுக்கு முன்). இது மறுசரிபார்ப்புக்குரியது.", verifiedDate);
            case TELUGU -> String.format("\n\nగమనిక: ఈ ప్రదేశం చివరిగా %s న ధృవీకరించబడింది (>180 రోజుల క్రితం), పునఃపరిಶೀಲన అవసరం.", verifiedDate);
            case MARATHI -> String.format("\n\nसूचना: या ठिकाणाची शेवटची पडताळणी %s रोजी झाली होती (>१८० दिवसांपूर्वी) आणि पुन पडताळणी आवश्यक आहे.", verifiedDate);
            case GUJARATI -> String.format("\n\nસૂચના: આ સ્થળની છેલ્લી ચકાસણી %s ના રોજ થઈ હતી (>૧૮૦ દિવસ પહેલા) અને પુનઃ ચકાસણી જરૂરી છે.", verifiedDate);
            case PUNJABI -> String.format("\n\nਸੂਚਨਾ: ਇਹ ਸਥਾਨ ਆਖਰੀ ਵਾਰ %s ਨੂੰ ਪ੍ਰਮਾਣਿਤ ਕੀਤਾ ਗਿਆ ਸੀ (>180 ਦਿਨ ਪਹਿਲਾਂ) ਅਤੇ ਮੁੜ ਪ੍ਰਮਾਣੀਕਰਨ ਦੀ ਲੋੜ ਹੈ।", verifiedDate);
            case KANNADA -> String.format("\n\nಸೂಚನೆ: ಈ ಸ್ಥಳವನ್ನು ಕೊನೆಯದಾಗಿ %s ರಂದು ಪರಿಶೀಲಿಸಲಾಗಿದೆ (>180 ದಿನಗಳ ಹಿಂದೆ) ಮತ್ತು ಮರುಪರಿಶೀಲನೆ ಅಗತ್ಯವಿದೆ.", verifiedDate);
            case MALAYALAM -> String.format("\n\nഅറിയിപ്പ്: ഈ സ്ഥലം അവസാനമായി പരിശോധിച്ചത് %s-ലാണ് (>180 ദിവസങ്ങൾക്ക് മുമ്പ്). പുനഃപരിശോധന ആവശ്യമാണ്.", verifiedDate);
            case URDU -> String.format("\n\nاطلاع: اس مقام کی آخری تصدیق %s کو ہوئی تھی (>180 دن قبل) اور دوبارہ تصدیق درکار ہے۔", verifiedDate);
            case HINGLISH -> String.format("\n\nNotice: Is venue ka last verification %s ko hua tha (>180 days pehle) aur ye community re-verification ke liye due hai.", verifiedDate);
            default -> String.format("\n\nNotice: This venue was last verified on %s (>180 days ago) and is due for community re-verification.", verifiedDate);
        };
    }

    /**
     * Community report insight disclaimer notice.
     */
    public String getCommunityReportNotice(SupportedLanguage lang, LocalDate reportDate, String description, String status) {
        return switch (lang) {
            case HINDI -> String.format("\n\nसमुदाय इनसाइट (असत्यापित): %s को सबमिट की गई एक सामुदायिक रिपोर्ट में उल्लेख किया गया: \"%s\" (स्थिति: %s)। नोट: सामुदायिक रिपोर्ट मॉडरेटर द्वारा स्वीकृत होने तक आधिकारिक स्थिति को नहीं बदलती हैं।", reportDate, description, status);
            case BENGALI -> String.format("\n\nকমিউনিটি ইনসাইট (অযাচাইকৃত): %s তারিখে জমা দেওয়া কমিউনিটি রিপোর্টে উল্লেখ করা হয়েছে: \"%s\" (স্ট্যাটাস: %s)। দ্রষ্টব্য: কমিউনিটি রিপোর্ট মডারেটর দ্বারা অনুমোদিত না হওয়া পর্যন্ত অফিসিয়াল স্ট্যাটাস পরিবর্তন করে না।", reportDate, description, status);
            case ODIA -> String.format("\n\nକମ୍ୟୁନିଟି ସୂଚନା (ଅଯାଞ୍ଚିତ): %s ରେ ଦାଖଲ ହୋଇଥିବା ରିପୋର୍ଟ ଅନୁସାରେ: \"%s\" (ସ୍ଥିତି: %s)। ସୂଚନା: ମଡରେଟର ଅନୁମୋଦନ ନକରିବା ପର୍ଯ୍ୟନ୍ତ ଏହା ଅଫିସିଆଲ୍ ସ୍ଥିତି ବଦଳାଇବ ନାହିଁ।", reportDate, description, status);
            case TAMIL -> String.format("\n\nசமூக அறிக்கை (சரிபார்க்கப்படாதது): %s அன்று பெறப்பட்ட சமூக அறிக்கை: \"%s\" (நிலை: %s). குறிப்பு: மதிப்பாய்வு செய்யப்படும் வரை இது உத்தியோகபூர்வ நிலையை மாற்றாது.", reportDate, description, status);
            case TELUGU -> String.format("\n\nకమ్యూనిటీ అంతర్దృష్టి (ధృవీకరించబడనిది): %s న సమర్పించిన నివేదిక: \"%s\" (స్థితి: %s). గమనిక: మోడరేటర్లు ఆమోదించే వరకు ఇది అధికారిక స్థితిని మార్చదు.", reportDate, description, status);
            case MARATHI -> String.format("\n\nसमुदाय अंतर्दृष्टी (अपडताळलेली): %s रोजी सबमिट केलेल्या अहवालात नमूद: \"%s\" (स्थिती: %s). टीप: नियंत्रकांनी मंजूर करेपर्यंत ही अधिकृत स्थिती बदलत नाही.", reportDate, description, status);
            case GUJARATI -> String.format("\n\nકોમ્યુનિટી ઇનસાઇટ (અચકાસાયેલ): %s ના રોજ સબમિટ કરાયેલ અહેવાલ: \"%s\" (સ્થિતિ: %s). નોંધ: મંજૂર ન થાય ત્યાં સુધી આ સત્તાવાર સ્થિતિ બદલતું નથી.", reportDate, description, status);
            case PUNJABI -> String.format("\n\nਕਮਿਊਨਿਟੀ ਰਿਪੋਰਟ (ਅਪ੍ਰਮਾਣਿਤ): %s ਨੂੰ ਦਰਜ ਰਿਪੋਰਟ ਵਿੱਚ ਜ਼ਿਕਰ ਕੀਤਾ ਗਿਆ: \"%s\" (ਸਥਿਤੀ: %s)। ਨੋਟ: ਮਨਜ਼ੂਰੀ ਤੱਕ ਇਹ ਅਧਿਕਾਰਤ ਸਥਿਤੀ ਨੂੰ ਨਹੀਂ ਬਦਲਦਾ।", reportDate, description, status);
            case KANNADA -> String.format("\n\nಸಮುದಾಯ ವರದಿ (ದೃಢೀಕರಿಸದ): %s ರಂದು ಸಲ್ಲಿಕೆಯಾದ ವರದಿ: \"%s\" (ಸ್ಥಿತಿ: %s). ಗಮನಿಸಿ: ಅನುಮೋದಿಸುವವರೆಗೆ ಇದು ಅಧಿಕೃತ ಸ್ಥಿತಿಯನ್ನು ಬದಲಾಯಿಸುವುದಿಲ್ಲ.", reportDate, description, status);
            case MALAYALAM -> String.format("\n\nകമ്മ്യൂണിറ്റി വിവരം (പരിശോധിക്കാത്തത്): %s-ൽ സമർപ്പിച്ച റിപ്പോർട്ട്: \"%s\" (നില: %s). ശ്രദ്ധിക്കുക: മോഡറേറ്റർമാർ അംഗീകരിക്കുന്നത് വരെ ഇത് ഔദ്യോഗിക നില മാറ്റില്ല.", reportDate, description, status);
            case URDU -> String.format("\n\nکمیونٹی رپورٹ (غیر تصدیق شدہ): %s کو جمع کرائی گئی رپورٹ: \"%s\" (حیثیت: %s)۔ نوٹ: منظوری تک یہ سرکاری حیثیت کو تبدیل نہیں کرتی۔", reportDate, description, status);
            case HINGLISH -> String.format("\n\nCommunity Insight (Unverified): %s ko submit ki gayi community report me note kiya gaya: \"%s\" (Status: %s). Note: Community submissions moderators dwara approve hone tak verified physical status modify nahi karti.", reportDate, description, status);
            default -> String.format("\n\nCommunity Insight (Unverified): A recent community report submitted on %s noted: \"%s\" (Status: %s). Note: Community submissions do not modify verified physical status until approved by moderators.", reportDate, description, status);
        };
    }

    /**
     * Follow-up suggestions in the target language mode.
     */
    public List<String> getSuggestedQuestions(SupportedLanguage lang, String venueName) {
        String name = venueName != null ? venueName : "this place";
        return switch (lang) {
            case HINDI -> List.of(
                    String.format("क्या %s में रैंप और लिफ्ट है?", name),
                    "आस-पास के सत्यापित सुलभ अस्पताल खोजें",
                    "AccessMap का Four-State Verification मॉडल क्या है?"
            );
            case BENGALI -> List.of(
                    String.format("%s-এ কি হুইলচেয়ার অ্যাক্সেস আছে?", name),
                    "কাছাকাছি যাচাইকৃত হাসপাতাল খুঁজুন",
                    "কিভাবে একটি অডিট পর্যবেক্ষণ জমা দেবেন?"
            );
            case ODIA -> List.of(
                    String.format("%s ରେ କଣ ହ୍ୱିଲଚେୟାର ସୁବିଧା ଅଛି?", name),
                    "ନିକଟସ୍ଥ ଯାଞ୍ଚ ହୋଇଥିବା ହସ୍ପିଟାଲ ଖୋଜନ୍ତୁ",
                    "AccessMap ର ଫୋର୍-ଷ୍ଟେଟ୍ ମଡେଲ୍ କଣ?"
            );
            case TAMIL -> List.of(
                    String.format("%s-ல் சக்கர நாற்காலி சாய்வுதளம் உள்ளதா?", name),
                    "அருகிலுள்ள சரிபார்க்கப்பட்ட மருத்துவமனைகளைக் கண்டறியவும்",
                    "ஒரு புதிய தணிக்கை அறிக்கையை எவ்வாறு சமர்ப்பிப்பது?"
            );
            case TELUGU -> List.of(
                    String.format("%s లో వీల్ చైర్ ర్యాంప్ ఉందా?", name),
                    "సమీపంలోని ప్రాప్యత గల ఆసుపత్రులను కనుగొనండి",
                    "AccessMap ఫోర్-స్టేట్ మోడల్ అంటే ఏమిటి?"
            );
            case MARATHI -> List.of(
                    String.format("%s मध्ये रॅम्प आणि लिफ्ट आहे का?", name),
                    "जवळील पडताळणी केलेली रुग्णालये शोधा",
                    "AccessMap चे फोर-स्टेट मॉडेल काय आहे?"
            );
            case GUJARATI -> List.of(
                    String.format("શું %s માં વ્હીલચેર પ્રવેશ છે?", name),
                    "નજીકની ચકાસાયેલ હોસ્પિટલો શોધો",
                    "ઓડિટ રિપોર્ટ કેવી રીતે સબમિટ કરવો?"
            );
            case PUNJABI -> List.of(
                    String.format("ਕੀ %s ਵਿੱਚ ਵ੍ਹੀਲਚੇਅਰ ਰੈਂਪ ਹੈ?", name),
                    "ਨੇੜਲੇ ਪ੍ਰਮਾਣਿਤ ਹਸਪਤਾਲ ਲੱਭੋ",
                    "AccessMap ਦਾ ਫੋਰ-ਸਟੇਟ ਮਾਡਲ ਕੀ ਹੈ?"
            );
            case KANNADA -> List.of(
                    String.format("%s ನಲ್ಲಿ ಗಾಲಿಕುರ್ಚಿ ಇಳಿಜಾರು ಇದೆಯೇ?", name),
                    "ಹತ್ತಿರದ ಪರಿಶೀಲಿಸಿದ ಆಸ್ಪತ್ರೆಗಳನ್ನು ಹುಡುಕಿ",
                    "ಹೊಸ ವರದಿಯನ್ನು ಹೇಗೆ ಸಲ್ಲಿಸುವುದು?"
            );
            case MALAYALAM -> List.of(
                    String.format("%s-ൽ വീൽചെയർ റാംപ് ഉണ്ടോ?", name),
                    "അടുത്തുള്ള ആശുപത്രികൾ കണ്ടെത്തുക",
                    "AccessMap ഫോർ-സ്റ്റേറ്റ് മോഡൽ എന്താണ്?"
            );
            case URDU -> List.of(
                    String.format("کیا %s میں وہیل چیئر ریمپ موجود ہے؟", name),
                    "قریبی تصدیق شدہ ہسپتال تلاش کریں",
                    "AccessMap کا فور اسٹیٹ ماڈਲ کیا ہے؟"
            );
            case HINGLISH -> List.of(
                    String.format("Kya %s me wheelchair ramp aur elevator hai?", name),
                    "Nearby verified accessible hospitals khojo",
                    "How does AccessMap Four-State Model work?"
            );
            default -> List.of(
                    String.format("Does %s have a wheelchair ramp and elevator?", name),
                    "Find nearby verified accessible hospitals",
                    "How does the AccessMap Four-State Model work?"
            );
        };
    }

    /**
     * Stage 1D: Localized introduction when returning similar place recommendations.
     */
    public String getSimilarPlacesIntro(SupportedLanguage lang, String venueName) {
        String name = venueName != null ? venueName : "this venue";
        return switch (lang) {
            case HINDI -> String.format("%s के समान AccessMap में सत्यापित स्थान (श्रेणी, स्थान और भौतिक सुलभता रिकॉर्ड के आधार पर):", name);
            case BENGALI -> String.format("%s-এর মতো AccessMap-এ যাচাইকৃত অনুরূপ স্থানসমূহ (বিভাগ, অবস্থান এবং অ্যাক্সেসিবিলিটি রেকর্ডের ভিত্তিতে):", name);
            case ODIA -> String.format("%s ପରି AccessMap ରେ ଯାଞ୍ଚ ହୋଇଥିବା ସ୍ଥାନଗୁଡ଼ିକ (ବିଭାଗ, ସ୍ଥାନ ଏବଂ ସୁବିଧା ରେକର୍ଡ ଅନୁଯାୟୀ):", name);
            case TAMIL -> String.format("%s போன்ற AccessMap-ல் சரிபார்க்கப்பட்ட இடங்கள் (வகை, இருப்பிடம் மற்றும் அணுகல் பதிவுகளின் அடிப்படையில்):", name);
            case TELUGU -> String.format("%s వంటి AccessMap లోని ధృవీకరించబడిన ప్రదేశాలు (కేటగిరీ, లొకేషన్ మరియు ప్రాప్యత రికార్డుల ఆధారంగా):", name);
            case MARATHI -> String.format("%s सारखी AccessMap मधील पडताळणी केलेली ठिकाणे (वर्ग, स्थान आणि सुलभता नोंदींच्या आधारे):", name);
            case GUJARATI -> String.format("%s જેવા AccessMap માં ચકાસાયેલ સ્થળો (કેટેગરી, સ્થળ અને ભૌતિક સુલભતા રેકોર્ડ્સ મુજબ):", name);
            case PUNJABI -> String.format("%s ਵਰਗੇ AccessMap ਵਿੱਚ ਪ੍ਰਮਾਣਿਤ ਸਥਾਨ (ਸ਼੍ਰੇਣੀ, ਸਥਾਨ ਅਤੇ ਪਹੁੰચਯੋਗਤਾ ਰਿਕਾਰਡ ਅਨੁਸਾਰ):", name);
            case KANNADA -> String.format("%s ನಂತಹ AccessMap ನಲ್ಲಿರುವ ಪರಿಶೀಲಿಸಿದ ಸ್ಥಳಗಳು (ವರ್ಗ, ಸ್ಥಳ ಮತ್ತು ಪ್ರವೇಶಸಾಧ್ಯತೆಯ ದಾಖಲೆಗಳ ಆಧಾರದ ಮೇಲೆ):", name);
            case MALAYALAM -> String.format("%s-ന് സമാനമായ AccessMap-ലെ പരിശോധിച്ചുറപ്പിച്ച സ്ഥലങ്ങൾ (വിഭാഗം, ലൊക്കേഷൻ, പ്രവേശനക്ഷമതാ രേഖകൾ എന്നിവ അടിസ്ഥാനമാക്കി):", name);
            case URDU -> String.format("%s جیسے AccessMap میں تصدیق شدہ مقامات (زمرہ، مقام اور رسائی کے ریکارڈز کے مطابق):", name);
            case HINGLISH -> String.format("%s ke similar places jo AccessMap database me verified hain (category, location aur physical accessibility ke basis par):", name);
            default -> String.format("Here are places in AccessMap similar to %s based on category, location, and verified accessibility records:", name);
        };
    }
}

