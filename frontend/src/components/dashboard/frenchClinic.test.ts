import { describe, expect, it } from "vitest";
import { dictionaries, type Dictionary } from "@/i18n/dictionaries";
import { MUTE_H_FIRST_WORDS, insertFrenchClinic } from "@/i18n/frenchClinic";
import { fill, withClinicName } from "./shared";

const fr = dictionaries.fr;
const en = dictionaries.en;

// name, rendered "de" phrase, rendered "que" phrase
const CASES: [string, string, string][] = [
  ["Atelier Beauté", "d'Atelier Beauté", "qu'Atelier Beauté"],
  ["Institut Zen", "d'Institut Zen", "qu'Institut Zen"],
  ["Élégance", "d'Élégance", "qu'Élégance"],
  ["Hôtel Spa", "d'Hôtel Spa", "qu'Hôtel Spa"],
  ["Harmonie", "d'Harmonie", "qu'Harmonie"],
  ["Hibou", "de Hibou", "que Hibou"],
  ["Hair Studio", "de Hair Studio", "que Hair Studio"],
  ["Yoga Studio", "de Yoga Studio", "que Yoga Studio"],
  ["Salon Belle", "de Salon Belle", "que Salon Belle"],
  ["Le Salon", "du Salon", "que Le Salon"],
  ["Les Ongles", "des Ongles", "que Les Ongles"],
  ["La Belle", "de La Belle", "que La Belle"],
  ["L'Atelier", "de L'Atelier", "que L'Atelier"],
  ["atelier zen", "d'atelier zen", "qu'atelier zen"],
  ["salon zen", "de salon zen", "que salon zen"],
  ["   Élégance  ", "d'Élégance", "qu'Élégance"],
];

const TEMPLATES: [string, (d: Dictionary) => string][] = [
  ["unsubscribe.title", (d) => d.unsubscribe.title],
  ["unsubscribe.text", (d) => d.unsubscribe.text],
  ["unsubscribe.doneTitle", (d) => d.unsubscribe.doneTitle],
  ["unsubscribe.recordedNamed", (d) => d.unsubscribe.recordedNamed],
  [
    "publicWaitlist.consentRequiredNamed",
    (d) => d.publicWaitlist.consentRequiredNamed,
  ],
  ["publicWaitlist.consentSms", (d) => d.publicWaitlist.consentSms],
  ["publicWaitlist.consentEmail", (d) => d.publicWaitlist.consentEmail],
  ["dashboard.qrAlt", (d) => d.dashboard.qrAlt],
  ["dashboard.attestSms", (d) => d.dashboard.attestSms],
  ["dashboard.attestEmail", (d) => d.dashboard.attestEmail],
  ["invite.title", (d) => d.invite.title],
];

function expectedFrench(template: string, de: string, que: string): string {
  if (template.includes("de {clinic}")) {
    return template.replace("de {clinic}", () => de);
  }
  expect(template).toContain("que {clinic}");
  return template.replace("que {clinic}", () => que);
}

describe("French interpolation of business names", () => {
  it.each(CASES)("renders every relevant message for %j", (name, de, que) => {
    for (const [key, get] of TEMPLATES) {
      const template = get(fr);
      const expected = expectedFrench(template, de, que);
      expect(fill(template, { clinic: name }), key).toBe(expected);
      expect(withClinicName(template, "fallback", name), key).toBe(expected);

      const english = get(en);
      expect(fill(english, { clinic: name }), key + " (en)").toBe(
        english.replaceAll("{clinic}", () => name),
      );
      expect(withClinicName(english, "fallback", name), key + " (en)").toBe(
        english.replaceAll("{clinic}", () => name.trim()),
      );
    }
  });

  it("covers every French dictionary string with de or que before a business name", () => {
    const found: string[] = [];
    const visit = (value: unknown): void => {
      if (typeof value === "string") {
        if (/\b(?:de|que)\s+\{clinic\}/i.test(value)) found.push(value);
      } else if (value && typeof value === "object") {
        Object.values(value).forEach(visit);
      }
    };
    visit(fr);
    expect([...found].sort()).toEqual(
      TEMPLATES.map(([, get]) => get(fr)).sort(),
    );
  });

  it("leaves calendar text and English templates unchanged except for interpolation", () => {
    for (const clinic of ["  Atelier Beauté  ", "Le Salon"]) {
      expect(fill(en.claim.calendarTitle, { service: "Cut", clinic })).toBe(
        "Cut – " + clinic,
      );
      expect(
        fill(en.claim.calendarDetails, { practitioner: "Alex", clinic }),
      ).toBe("Practitioner: Alex\nBusiness: " + clinic);
      expect(fill("de {clinic}", { clinic }, "en")).toBe("de " + clinic);
    }
    expect(
      fill(fr.claim.calendarDetails, {
        practitioner: "Alex",
        clinic: "Atelier Beauté",
      }),
    ).toBe("Praticien : Alex\nÉtablissement : Atelier Beauté");
    expect(fill("Other {service}", { service: "Atelier" })).toBe(
      "Other Atelier",
    );
  });
});

describe("French clinic helper", () => {
  it.each(CASES)("formats %j", (name, de, que) => {
    expect(insertFrenchClinic("de {clinic}", "de", " ", name)).toBe(de);
    expect(insertFrenchClinic("que {clinic}", "que", " ", name)).toBe(que);
  });

  it("elides before every listed vowel, including uppercase and decomposed accents", () => {
    const vowels = "a e i o u à â ä é è ê ë î ï ô ö ù û ü".split(" ");
    for (const vowel of vowels) {
      for (const v of [vowel, vowel.toUpperCase()]) {
        const name = v + "tude";
        expect(insertFrenchClinic("", "de", " ", name)).toBe("d'" + name);
        expect(insertFrenchClinic("", "de", " ", name.normalize("NFD"))).toBe(
          "d'" + name.normalize("NFD"),
        );
      }
    }
    expect(insertFrenchClinic("", "de", " ", "yoga")).toBe("de yoga");
  });

  it("elides only before the documented whole mute-h words", () => {
    expect(MUTE_H_FIRST_WORDS).toEqual([
      "Hôtel",
      "Harmonie",
      "Hygiène",
      "Herboristerie",
      "Homéopathie",
      "Horizon",
      "Héritage",
      "Huile",
      "Humain",
      "Hôpital",
      "Hélène",
    ]);
    for (const word of MUTE_H_FIRST_WORDS) {
      const plain = word.normalize("NFD").replace(/[\u0300-\u036f]/g, "");
      for (const variant of [word, word.toLowerCase(), plain.toUpperCase()]) {
        const name = variant + " Plus";
        expect(insertFrenchClinic("", "de", " ", name)).toBe("d'" + name);
      }
    }
    expect(insertFrenchClinic("", "de", " ", "Hôtelier")).toBe("de Hôtelier");
    expect(insertFrenchClinic("", "de", " ", "Hibou Hôtel")).toBe(
      "de Hibou Hôtel",
    );
  });

  it.each([
    ["De {clinic}", "Atelier", "D'Atelier"],
    ["Que {clinic}", "Atelier", "Qu'Atelier"],
    ["De {clinic}", "Le Salon", "Du Salon"],
    ["De {clinic}", "Les Ongles", "Des Ongles"],
    ["de {clinic}", "Le", "de Le"],
    ["de {clinic}", "Les", "de Les"],
    ["de {clinic}", "Lea Salon", "de Lea Salon"],
    ["de {clinic}", "Lena", "de Lena"],
    ["de {clinic}", "Le-Salon", "de Le-Salon"],
    [
      "Le nom de l’équipe de {clinic}",
      "Atelier",
      "Le nom de l’équipe d’Atelier",
    ],
    [
      "Le nom de l’équipe pour que {clinic}",
      "Atelier",
      "Le nom de l’équipe pour qu’Atelier",
    ],
    [
      "Le nom de l'équipe de {clinic}",
      "Atelier",
      "Le nom de l'équipe d'Atelier",
    ],
    ["monde {clinic}", "Atelier", "monde Atelier"],
    ["de {clinic}", "{service}", "de {service}"],
  ])("renders %j with %j", (template, clinic, expected) => {
    expect(fill(template, { clinic, service: "Wrong" }, "fr")).toBe(expected);
  });

  it("does not contract Lesly because Les is not a separate article", () => {
    expect(insertFrenchClinic("de {clinic}", "de", " ", "Lesly")).toBe(
      "de Lesly",
    );
    expect(fill(fr.unsubscribe.title, { clinic: "Lesly" })).toBe(
      "Se désinscrire des courriels de Lesly ?",
    );
    expect(fill(fr.unsubscribe.title, { clinic: "Les Ongles" })).toBe(
      "Se désinscrire des courriels des Ongles ?",
    );
  });

  it("keeps other interpolated values from being interpreted again", () => {
    expect(
      fill(
        "{service} – de {clinic}",
        {
          service: "de {clinic}",
          clinic: "Atelier",
        },
        "fr",
      ),
    ).toBe("de {clinic} – d'Atelier");
  });
});

it("keeps the previously approved generic fallback texts identical", () => {
  const expected: [string, string][] = [
    [
      fr.claim.ineligibleContact,
      "Contactez l'établissement si vous avez des questions.",
    ],
    [fr.publicWaitlist.clinic, "Établissement"],
    [
      fr.publicWaitlist.consentRequired,
      "Cochez cette case pour que l'établissement puisse vous prévenir.",
    ],
    [
      fr.publicWaitlist.errorNotFound,
      "Cet établissement ou ce service est introuvable. Rechargez la page pour voir les services offerts.",
    ],
    [
      fr.publicWaitlist.alreadyText,
      "Tout est en ordre : votre inscription est bien enregistrée. L'établissement vous préviendra si un créneau se libère.",
    ],
    [
      fr.publicWaitlist.notFoundText,
      "Vérifiez que le lien est complet, ou demandez à votre établissement de vous l'envoyer de nouveau.",
    ],
    [fr.unsubscribe.clinicFallback, "votre établissement"],
    [
      fr.unsubscribe.recorded,
      "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cet établissement.",
    ],
    [
      fr.dashboard.qrUnavailable,
      "Le code QR de votre établissement n'est pas disponible pour l'instant.",
    ],
    [
      en.claim.ineligibleContact,
      "Contact the business if you have any questions.",
    ],
    [en.publicWaitlist.clinic, "Business"],
    [
      en.publicWaitlist.consentRequired,
      "Check this box so the business can notify you.",
    ],
    [
      en.publicWaitlist.errorNotFound,
      "This business or service could not be found. Reload the page to see the services it offers.",
    ],
    [
      en.publicWaitlist.alreadyText,
      "Everything is in order: your registration is on file. You will be notified if a slot opens up.",
    ],
    [
      en.publicWaitlist.notFoundText,
      "Check that the link is complete, or ask your business to send it to you again.",
    ],
    [en.unsubscribe.clinicFallback, "your business"],
    [
      en.unsubscribe.recorded,
      "Your request has been recorded. You will no longer receive emails from this business.",
    ],
  ];
  for (const [actual, text] of expected) {
    expect(Buffer.from(actual).toString("hex")).toBe(
      Buffer.from(text).toString("hex"),
    );
  }
  for (const lang of ["fr", "en"] as const) {
    const d = dictionaries[lang];
    for (const template of [
      d.unsubscribe.title,
      d.unsubscribe.text,
      d.unsubscribe.doneTitle,
    ]) {
      expect(fill(template, { clinic: d.unsubscribe.clinicFallback })).toBe(
        template.replace("{clinic}", d.unsubscribe.clinicFallback),
      );
    }
    for (const missing of [undefined, null, "", "   "]) {
      expect(
        withClinicName(
          d.publicWaitlist.consentRequiredNamed,
          d.publicWaitlist.consentRequired,
          missing,
        ),
      ).toBe(d.publicWaitlist.consentRequired);
    }
  }
});
