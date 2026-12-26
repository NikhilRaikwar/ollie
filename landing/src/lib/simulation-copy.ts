import { examples, type DemoFlow, type DemoLanguage } from "./demo-examples";
import { regionalDemo } from "./regional-demo";

type BaseLanguage = "Hindi" | "Tamil" | "Marathi" | "Hinglish";
type Copy = {
  found: string; playing: string; summary: string; shield: string;
  cancelled: string; continued: string; listening: string; thinking: string;
};
const baseCopy: Record<BaseLanguage, Copy> = {
  Hindi: {
    found: "मिल गया! यह आपका आधार कार्ड है।",
    playing: "मिल गया, एपिसोड का प्रीव्यू चल रहा है।",
    summary: "बिल ₹1,240 का है। इसे 18 जून तक भरना है।",
    shield: "प्राप्तकर्ता अनजान है। क्या आप विवरण जाँचकर आगे बढ़ना चाहते हैं?",
    cancelled: "सुरक्षित रूप से रद्द किया।",
    continued: "प्रीव्यू में आगे बढ़े। कोई भुगतान नहीं हुआ।",
    listening: "सुन रहा हूँ…", thinking: "देख रहा हूँ…",
  },
  Tamil: {
    found: "கிடைத்துவிட்டது! இதுதான் உங்கள் ஆதார் அட்டை.",
    playing: "கிடைத்துவிட்டது, எபிசோட் முன்னோட்டம் இயங்குகிறது.",
    summary: "பில் ₹1,240. ஜூன் 18க்குள் செலுத்த வேண்டும்.",
    shield: "பெறுநர் தெரியாதவர். விவரங்களைச் சரிபார்த்து தொடர விரும்புகிறீர்களா?",
    cancelled: "பாதுகாப்பாக ரத்து செய்யப்பட்டது.",
    continued: "முன்னோட்டம் தொடர்கிறது. பணம் செலுத்தப்படவில்லை.",
    listening: "கேட்கிறேன்…", thinking: "பார்க்கிறேன்…",
  },
  Marathi: {
    found: "सापडले! हे तुमचे आधार कार्ड आहे.",
    playing: "सापडले, भागाचे पूर्वदृश्य सुरू आहे.",
    summary: "बिल ₹1,240 आहे. 18 जूनपर्यंत भरायचे आहे.",
    shield: "प्राप्तकर्ता अनोळखी आहे. तपशील तपासून पुढे जायचे का?",
    cancelled: "सुरक्षितपणे रद्द केले.",
    continued: "पूर्वदृश्य पुढे गेले. पैसे दिले नाहीत.",
    listening: "ऐकत आहे…", thinking: "पाहत आहे…",
  },
  Hinglish: {
    found: "Mil gaya! Ye aapka Aadhaar card hai.",
    playing: "Mil gaya, episode preview chal raha hai.",
    summary: "Bill ₹1,240 ka hai. 18 June tak bharna hai.",
    shield: "Recipient unknown hai. Details check karke aage badhna hai?",
    cancelled: "Cancelled safely.",
    continued: "Preview mein aage badhe. Koi payment nahi hua.",
    listening: "Sun raha hoon…", thinking: "Dekh raha hoon…",
  },
};

type Labels = {
  summary: string; amount: string; date: string; dateValue: string; status: string; due: string;
  payment: string; cancel: string; continue: string;
};
const baseLabels: Record<BaseLanguage, Labels> = {
  Hindi: { summary: "बिल का सार", amount: "कुल राशि", date: "अंतिम तारीख", dateValue: "18 जून", status: "स्थिति", due: "बकाया", payment: "भुगतान जाँच", cancel: "रद्द करें", continue: "आगे बढ़ें" },
  Tamil: { summary: "பில் சுருக்கம்", amount: "மொத்த தொகை", date: "கடைசி தேதி", dateValue: "ஜூன் 18", status: "நிலை", due: "நிலுவை", payment: "பணம் செலுத்தல் சரிபார்ப்பு", cancel: "ரத்து", continue: "தொடரவும்" },
  Marathi: { summary: "बिलाचा सारांश", amount: "एकूण रक्कम", date: "अंतिम तारीख", dateValue: "18 जून", status: "स्थिती", due: "बाकी", payment: "पेमेंट तपासणी", cancel: "रद्द करा", continue: "पुढे जा" },
  Hinglish: { summary: "Bill summary", amount: "Total amount", date: "Due date", dateValue: "18 June", status: "Status", due: "Due", payment: "Payment check", cancel: "Cancel", continue: "Continue" },
};

export const simulationCopy = {
  ...baseCopy,
  ...Object.fromEntries(Object.entries(regionalDemo).map(([language, copy]) => [language, {
    found: copy.status[0], playing: copy.status[1], summary: copy.status[2], shield: copy.status[3],
    cancelled: copy.status[4], continued: copy.status[5], listening: copy.status[6], thinking: copy.scan[0],
  }])),
} as Record<DemoLanguage, Copy>;

export const simulationLabels = {
  ...baseLabels,
  ...Object.fromEntries(Object.entries(regionalDemo).map(([language, copy]) => [language, {
    summary: copy.labels[0], amount: copy.labels[1], date: copy.labels[2], dateValue: copy.labels[3],
    status: copy.labels[4], due: copy.labels[5], payment: copy.labels[6],
    cancel: language === "English" ? "Cancel" : copy.status[4],
    continue: language === "English" ? "Continue" : copy.payment[1],
  }])),
} as Record<DemoLanguage, Labels>;

export function requestFor(flow: DemoFlow, language: DemoLanguage) {
  return examples[flow][language].request;
}
