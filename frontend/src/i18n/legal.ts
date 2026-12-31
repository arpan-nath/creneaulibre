import { CONTACT_EMAIL } from "@/lib/contact";
import type { Lang } from "./dictionaries";

/** A paragraph, or a bulleted list. */
type LegalBlock = string | readonly { term?: string; text: string }[];

export interface LegalContent {
  title: string;
  updated: string;
  intro: string;
  sections: readonly { title: string; blocks: readonly LegalBlock[] }[];
}

// Kept out of the dictionaries: only the legal pages need to load these texts.

export const privacy: Record<Lang, LegalContent> = {
  fr: {
    title: "Politique de confidentialité",
    updated: "Dernière mise à jour : 31 décembre 2026",
    intro:
      "Cette politique explique quels renseignements personnels CréneauLibre recueille, à quoi ils servent, qui les traite et comment exercer vos droits, conformément à la Loi 25 du Québec et à la Loi canadienne anti-pourriel (LCAP).",
    sections: [
      {
        title: "Responsable de la protection des renseignements personnels",
        blocks: [
          "CréneauLibre est exploité par Arpan Nath, qui agit aussi à titre de responsable de la protection des renseignements personnels au sens de la Loi 25.",
          [
            { term: "Nom", text: "Arpan Nath" },
            { term: "Courriel", text: CONTACT_EMAIL },
            { term: "Lieu", text: "Québec, Canada" },
          ],
        ],
      },
      {
        title: "Renseignements recueillis",
        blocks: [
          "Nous recueillons les renseignements suivants :",
          [
            {
              term: "Clinique",
              text: "nom de la clinique.",
            },
            {
              term: "Comptes d'utilisateur",
              text: "adresse courriel, mot de passe haché et rôle dans la clinique (propriétaire ou membre de l'équipe).",
            },
            {
              term: "Créneaux publiés",
              text: "nom du praticien.",
            },
            {
              term: "Patients et clients inscrits à une liste d'attente",
              text: "nom, adresse courriel ou numéro de téléphone (ou les deux), ainsi que la date et l'heure du consentement explicite.",
            },
            {
              term: "Journal d'audit",
              text: "adresse courriel et rôle de la personne qui effectue une action dans la clinique. Ces renseignements y sont conservés à des fins de traçabilité, même après la suppression du compte d'un membre de l'équipe.",
            },
          ],
        ],
      },
      {
        title: "Utilisation des renseignements",
        blocks: [
          "Les renseignements des personnes inscrites à une liste d'attente servent strictement à :",
          [
            { text: "leur envoyer des alertes lorsqu'un créneau annulé se libère ;" },
            { text: "gérer la liste d'attente de la clinique." },
          ],
          "Les renseignements des comptes permettent aux cliniques et à leur équipe d'utiliser ces fonctions.",
          "Nous ne vendons aucun renseignement personnel et nous n'en transmettons aucun à des tiers à des fins de prospection ou de marketing.",
        ],
      },
      {
        title: "Fournisseurs de services",
        blocks: [
          "Pour faire fonctionner le service, nous faisons appel aux fournisseurs suivants, chacun pour un rôle précis :",
          [
            {
              term: "Railway",
              text: "hébergement de l'application et de la base de données MySQL.",
            },
            { term: "Cloudflare", text: "DNS et acheminement des courriels." },
            { term: "Twilio", text: "envoi des SMS." },
            { term: "Resend", text: "envoi des courriels transactionnels." },
            {
              term: "Stripe",
              text: "facturation des cliniques. Les numéros de carte de crédit sont traités exclusivement par Stripe et ne sont jamais conservés par CréneauLibre.",
            },
          ],
          "Ces sous-traitants (Railway, Cloudflare, Twilio, Resend et Stripe) traitent des données à l'extérieur du Québec, aux États-Unis ou en Europe.",
        ],
      },
      {
        title: "Conservation des renseignements",
        blocks: [
          "La durée de conservation dépend du type de clinique :",
          [
            {
              term: "Cliniques",
              text: "les renseignements personnels sont conservés tant que le compte de la clinique est actif ou jusqu'à ce qu'une demande de suppression soit présentée.",
            },
            {
              term: "Cliniques de démonstration",
              text: "les cliniques créées pour essayer la démo, avec toutes les données qu'elles contiennent, sont supprimées automatiquement après 24 heures.",
            },
          ],
        ],
      },
      {
        title: "Consentement et désinscription",
        blocks: [
          "Le consentement est demandé séparément pour chaque canal, SMS et courriel. Lorsqu'une personne s'inscrit elle-même en ligne, elle coche une case pour chaque canal choisi ; aucune case n'est cochée d'avance.",
          "Lorsqu'une clinique ajoute elle-même un patient à sa liste d'attente, elle doit attester, pour chaque moyen de contact saisi, que ce patient a accepté de recevoir des messages de la clinique par ce canal au sujet des places libérées. La clinique est responsable d'obtenir ce consentement avant l'ajout.",
          "Vous pouvez retirer votre consentement à tout moment : répondez STOP à un SMS pour ne plus recevoir de SMS de CréneauLibre, pour toutes les cliniques qui utilisent ce service, ou utilisez le lien de désinscription présent dans chaque courriel pour ne plus recevoir les courriels de cette clinique. La désinscription d'un canal ne s'applique pas à l'autre. La clinique ne peut pas annuler votre désinscription ni réactiver un canal dont vous vous êtes désinscrit.",
        ],
      },
      {
        title: "Vos droits",
        blocks: [
          "Conformément à la Loi 25 et à la LCAP, vous disposez en tout temps des droits suivants :",
          [
            {
              term: "Accès",
              text: "demander quels renseignements nous détenons à votre sujet et en obtenir une copie.",
            },
            {
              term: "Rectification",
              text: "faire corriger un renseignement inexact ou incomplet.",
            },
            {
              term: "Suppression",
              text: "demander la suppression de vos renseignements.",
            },
            {
              term: "Retrait du consentement",
              text: "vous désinscrire d'un canal (STOP pour les SMS, dans toutes les cliniques utilisant ce service ; lien de désinscription pour les courriels de la clinique concernée) ou demander à la clinique de vous retirer de la liste d'attente.",
            },
          ],
          `Pour exercer ces droits, adressez-vous à votre clinique ou écrivez à ${CONTACT_EMAIL}. Pour ne plus recevoir de SMS, vous pouvez aussi répondre STOP à l'un de nos messages.`,
          "Vous pouvez également porter plainte auprès de la Commission d'accès à l'information du Québec (CAI).",
        ],
      },
      {
        title: "Nous joindre",
        blocks: [
          `Pour toute question sur cette politique ou sur vos renseignements personnels, écrivez à Arpan Nath à ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
  en: {
    title: "Privacy Policy",
    updated: "Last updated: December 31, 2026",
    intro:
      "This policy explains what personal information CréneauLibre collects, what it is used for, who processes it and how to exercise your rights, in accordance with Quebec's Law 25 and Canada's Anti-Spam Legislation (CASL).",
    sections: [
      {
        title: "Privacy officer",
        blocks: [
          "CréneauLibre is operated by Arpan Nath, who also acts as the person in charge of the protection of personal information (privacy officer) under Law 25.",
          [
            { term: "Name", text: "Arpan Nath" },
            { term: "Email", text: CONTACT_EMAIL },
            { term: "Location", text: "Québec, Canada" },
          ],
        ],
      },
      {
        title: "Information we collect",
        blocks: [
          "We collect the following information:",
          [
            {
              term: "Clinic",
              text: "clinic name.",
            },
            {
              term: "User accounts",
              text: "email address, hashed password and role in the clinic (owner or staff).",
            },
            {
              term: "Published slots",
              text: "practitioner name.",
            },
            {
              term: "Patients and clients on a waitlist",
              text: "name, email address or phone number (or both), and the date and time of their explicit consent.",
            },
            {
              term: "Audit log",
              text: "email address and role of the person who performs an action in the clinic. This information is kept there for traceability, even after a team member's account is removed.",
            },
          ],
        ],
      },
      {
        title: "How we use it",
        blocks: [
          "Information about people on a waitlist is used strictly to:",
          [
            { text: "send them alerts when a cancelled slot opens up;" },
            { text: "manage the clinic's waitlist." },
          ],
          "Account information lets clinics and their teams use these features.",
          "We do not sell any personal information, and we do not share it with third parties for prospecting or marketing.",
        ],
      },
      {
        title: "Service providers",
        blocks: [
          "To run the service, we rely on the following providers, each for a specific role:",
          [
            {
              term: "Railway",
              text: "hosting of the application and its MySQL database.",
            },
            { term: "Cloudflare", text: "DNS and email routing." },
            { term: "Twilio", text: "SMS delivery." },
            { term: "Resend", text: "transactional emails." },
            {
              term: "Stripe",
              text: "clinic billing. Credit card numbers are processed exclusively by Stripe and are never stored by CréneauLibre.",
            },
          ],
          "These subprocessors (Railway, Cloudflare, Twilio, Resend and Stripe) process data outside Québec, in the United States or Europe.",
        ],
      },
      {
        title: "Data retention",
        blocks: [
          "How long we keep information depends on the type of clinic:",
          [
            {
              term: "Clinics",
              text: "personal information is kept for as long as the clinic's account is active or until a deletion request is submitted.",
            },
            {
              term: "Demo clinics",
              text: "clinics created to try the demo, along with all the data they contain, are automatically deleted after 24 hours.",
            },
          ],
        ],
      },
      {
        title: "Consent and unsubscribing",
        blocks: [
          "Consent is requested separately for each channel, text message (SMS) and email. When people sign up online themselves, they check one box for each channel they choose; no box is checked in advance.",
          "When a clinic adds a patient to its waitlist itself, it must attest, for each contact method entered, that the patient agreed to receive messages from the clinic through that channel about freed-up slots. The clinic is responsible for obtaining this consent before adding the patient.",
          "You can withdraw your consent at any time: reply STOP to a text message to stop receiving text messages from CréneauLibre, for every clinic that uses this service, or use the unsubscribe link in every email to stop receiving emails from that clinic. Unsubscribing from one channel does not apply to the other. The clinic cannot reverse your opt-out or reactivate a channel you unsubscribed from.",
        ],
      },
      {
        title: "Your rights",
        blocks: [
          "In accordance with Law 25 and CASL, you have the following rights at any time:",
          [
            {
              term: "Access",
              text: "find out what information we hold about you and get a copy of it.",
            },
            {
              term: "Rectification",
              text: "have inaccurate or incomplete information corrected.",
            },
            { term: "Deletion", text: "have your information deleted." },
            {
              term: "Withdrawal of consent",
              text: "unsubscribe from a channel (STOP for text messages, for every clinic using this service; unsubscribe link for that clinic's emails) or ask the clinic to remove you from the waitlist.",
            },
          ],
          `To exercise these rights, contact your clinic or write to ${CONTACT_EMAIL}. To stop receiving text messages, you can also reply STOP to any of them.`,
          "You also have the right to file a complaint with Quebec's Commission d'accès à l'information (CAI).",
        ],
      },
      {
        title: "Contact us",
        blocks: [
          `For any question about this policy or your personal information, write to Arpan Nath at ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
};

export const terms: Record<Lang, LegalContent> = {
  fr: {
    title: "Conditions d'utilisation",
    updated: "Dernière mise à jour : décembre 2026",
    intro:
      "Ces conditions encadrent l'utilisation de CréneauLibre par les cliniques, les salons et leur équipe. En utilisant le service, vous les acceptez.",
    sections: [
      {
        title: "Le service",
        blocks: [
          "CréneauLibre est une plateforme en ligne de gestion de liste d'attente et d'alertes de créneaux annulés, destinée aux cliniques et aux salons. Lorsqu'un rendez-vous est annulé, le créneau est offert par SMS ou courriel aux personnes inscrites à la liste d'attente.",
        ],
      },
      {
        title: "Essai gratuit et forfaits",
        blocks: [
          "Chaque nouvelle clinique profite d'un essai gratuit de 14 jours. Les forfaits offerts ensuite sont :",
          [
            { term: "Forfait Solo", text: "29\u00a0$ CA / mois" },
            { term: "Forfait Clinique", text: "49\u00a0$ CA / mois" },
          ],
          "Vous pouvez annuler votre abonnement en tout temps dans le portail de facturation Stripe.",
        ],
      },
      {
        title: "Responsabilités de la clinique",
        blocks: [
          "La clinique ou le salon qui utilise CréneauLibre s'engage à :",
          [
            {
              text: "respecter la Loi 25 du Québec et la Loi canadienne anti-pourriel (LCAP) à l'égard de ses patients et clients ;",
            },
            {
              text: "obtenir un consentement valide avant d'inscrire une personne à la liste d'attente ;",
            },
            {
              text: "donner suite sans délai aux demandes de désinscription et de retrait du consentement ;",
            },
            {
              text: "publier des créneaux exacts et à jour.",
            },
          ],
        ],
      },
      {
        title: "Utilisation acceptable",
        blocks: [
          "Il est interdit d'utiliser CréneauLibre pour :",
          [
            { text: "envoyer des pourriels ou des messages non sollicités ;" },
            { text: "transmettre des messages illégaux ;" },
            {
              text: "abuser de la plateforme ou en perturber le fonctionnement.",
            },
          ],
        ],
      },
      {
        title: "Disponibilité et limitation de responsabilité",
        blocks: [
          "Nous déployons des efforts raisonnables pour assurer le bon fonctionnement du service, qui est toutefois fourni « tel quel », sans garantie de disponibilité ininterrompue.",
          "Dans la mesure permise par la loi, CréneauLibre n'est pas responsable :",
          [
            { text: "des rendez-vous manqués ou des créneaux non comblés ;" },
            {
              text: "des retards de livraison des SMS attribuables aux fournisseurs de télécommunications ;",
            },
            { text: "des dommages indirects." },
          ],
        ],
      },
      {
        title: "Droit applicable",
        blocks: [
          "Ces conditions sont régies par les lois en vigueur dans la province de Québec, au Canada.",
        ],
      },
      {
        title: "Nous joindre",
        blocks: [
          `Pour toute question sur ces conditions, écrivez à ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
  en: {
    title: "Terms of Service",
    updated: "Last updated: December 2026",
    intro:
      "These terms govern the use of CréneauLibre by clinics, salons and their teams. By using the service, you agree to them.",
    sections: [
      {
        title: "The service",
        blocks: [
          "CréneauLibre is an online waitlist and cancelled appointment slot alert platform for clinics and salons. When an appointment is cancelled, the slot is offered by text message or email to the people on the waitlist.",
        ],
      },
      {
        title: "Free trial and plans",
        blocks: [
          "Every new clinic gets a 14-day free trial. The plans available afterwards are:",
          [
            { term: "Solo plan", text: "$29 CAD / month" },
            { term: "Clinic plan (Clinique)", text: "$49 CAD / month" },
          ],
          "You can cancel your subscription at any time in the Stripe billing portal.",
        ],
      },
      {
        title: "Clinic responsibilities",
        blocks: [
          "Clinics and salons that use CréneauLibre agree to:",
          [
            {
              text: "comply with Quebec's Law 25 and Canada's Anti-Spam Legislation (CASL) in their dealings with patients and clients;",
            },
            {
              text: "obtain valid consent before adding anyone to the waitlist;",
            },
            {
              text: "promptly honour opt-outs and withdrawals of consent;",
            },
            { text: "publish accurate, up-to-date appointment slots." },
          ],
        ],
      },
      {
        title: "Acceptable use",
        blocks: [
          "You may not use CréneauLibre to:",
          [
            { text: "send spam or unsolicited messages;" },
            { text: "send unlawful messages;" },
            { text: "abuse the platform or disrupt its operation." },
          ],
        ],
      },
      {
        title: "Availability and limitation of liability",
        blocks: [
          "We make reasonable efforts to keep the service running properly, but it is provided “as is”, with no guarantee of uninterrupted availability.",
          "To the extent permitted by law, CréneauLibre is not liable for:",
          [
            { text: "missed bookings or unfilled slots;" },
            { text: "SMS delays caused by telecommunications carriers;" },
            { text: "indirect damages." },
          ],
        ],
      },
      {
        title: "Governing law",
        blocks: [
          "These terms are governed by the laws in force in the Province of Québec, Canada.",
        ],
      },
      {
        title: "Contact us",
        blocks: [
          `For any question about these terms, write to ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
};
