import { regionalDemo } from "./regional-demo";

export const demoLanguages = ["Hinglish", "Hindi", "English", "Tamil", "Telugu", "Marathi", "Bengali", "Gujarati", "Kannada", "Malayalam", "Punjabi"] as const;
export type DemoLanguage = typeof demoLanguages[number];
type BaseLanguage = "Hindi" | "Tamil" | "Marathi" | "Hinglish";
export const demoFlows = ["Find a file", "Search YouTube", "Scan & Explain", "Confirm a payment"] as const;
export type DemoFlow = typeof demoFlows[number];

type Example = { request: string; steps: string[]; confirmation?: string };

// Each example is a preview. No device actions or payments are performed.
const baseExamples: Record<DemoFlow, Record<BaseLanguage, Example>> = {
  "Find a file": {
    Hindi: { request: "मेरे फ़ोन में आधार कार्ड ढूँढो।", steps: ["Files खोलता हूँ।", "खोज में ‘Aadhaar’ लिखता हूँ।", "मिलती हुई फ़ाइलें दिखा रहा हूँ।"] },
    Tamil: { request: "என் போனில் ஆதார் கார்டைக் கண்டுபிடி.", steps: ["Files செயலியைத் திறக்கிறேன்.", "தேடலில் ‘Aadhaar’ என எழுதுகிறேன்.", "பொருந்தும் கோப்புகளைக் காட்டுகிறேன்."] },
    Marathi: { request: "माझ्या फोनमध्ये आधार कार्ड शोध.", steps: ["Files उघडतो.", "शोधात ‘Aadhaar’ लिहितो.", "जुळणाऱ्या फाइल्स दाखवतो."] },
    Hinglish: { request: "Mere phone mein Aadhaar card dhundho.", steps: ["Files khol raha hoon.", "Search mein ‘Aadhaar’ type kar raha hoon.", "Matching files dikha raha hoon."] },
  },
  "Search YouTube": {
    Hindi: { request: "YouTube पर तारक मेहता खोजो।", steps: ["YouTube खोलता हूँ।", "‘Taarak Mehta’ खोजता हूँ।", "खोज के नतीजे तैयार हैं।"] },
    Tamil: { request: "YouTube இல் தாரக் மேத்தாவைத் தேடு.", steps: ["YouTube ஐத் திறக்கிறேன்.", "‘Taarak Mehta’ எனத் தேடுகிறேன்.", "தேடல் முடிவுகள் தயாராக உள்ளன."] },
    Marathi: { request: "YouTube वर तारक मेहता शोध.", steps: ["YouTube उघडतो.", "‘Taarak Mehta’ शोधतो.", "शोधाचे निकाल तयार आहेत."] },
    Hinglish: { request: "YouTube par Taarak Mehta search karo.", steps: ["YouTube khol raha hoon.", "‘Taarak Mehta’ search kar raha hoon.", "Search results ready hain."] },
  },
  "Scan & Explain": {
    Hindi: { request: "इस बिल को आसान भाषा में समझाओ।", steps: ["चुना हुआ बिल पढ़ता हूँ।", "राशि और तारीख पहचानता हूँ।", "सारांश समझाता हूँ और पढ़कर सुनाता हूँ।"] },
    Tamil: { request: "இந்த பில்லை எளிதாக விளக்கு.", steps: ["தேர்ந்தெடுத்த பில்லைப் படிக்கிறேன்.", "தொகையையும் தேதியையும் பார்க்கிறேன்.", "சுருக்கத்தை விளக்கிப் படிக்கிறேன்."] },
    Marathi: { request: "हे बिल सोप्या भाषेत समजावून सांग.", steps: ["निवडलेले बिल वाचतो.", "रक्कम आणि तारीख पाहतो.", "सारांश समजावून वाचतो."] },
    Hinglish: { request: "Ye bill simple language mein samjhao.", steps: ["Selected bill padh raha hoon.", "Amount aur date dekh raha hoon.", "Summary samjha kar suna raha hoon."] },
  },
  "Confirm a payment": {
    Hindi: { request: "इस भुगतान को पूरा करो।", steps: ["भुगतान का विवरण दिखाता हूँ।"], confirmation: "₹500 का भुगतान करने से पहले आपकी पुष्टि चाहिए। आगे बढ़ें?" },
    Tamil: { request: "இந்தப் பணப்பரிவர்த்தனையை முடி.", steps: ["பணம் செலுத்தும் விவரங்களைக் காட்டுகிறேன்."], confirmation: "₹500 செலுத்தும் முன் உங்கள் உறுதி தேவை. தொடரலாமா?" },
    Marathi: { request: "हे पेमेंट पूर्ण कर.", steps: ["पेमेंटचा तपशील दाखवतो."], confirmation: "₹500 देण्यापूर्वी तुमची पुष्टी हवी. पुढे जाऊ?" },
    Hinglish: { request: "Ye payment complete karo.", steps: ["Payment details dikha raha hoon."], confirmation: "₹500 pay karne se pehle aapki confirmation chahiye. Aage badhein?" },
  },
};

export const examples = Object.fromEntries(demoFlows.map((flow, index) => {
  const regional = Object.fromEntries(Object.entries(regionalDemo).map(([language, copy]) => {
    const steps = [copy.file, copy.youtube, copy.scan, [copy.payment[0]]][index];
    return [language, { request: copy.requests[index], steps, ...(index === 3 ? { confirmation: copy.payment[1] } : {}) }];
  }));
  return [flow, { ...baseExamples[flow], ...regional }];
})) as Record<DemoFlow, Record<DemoLanguage, Example>>;
