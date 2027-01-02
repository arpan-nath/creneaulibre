import { screen, within } from "@testing-library/react";
import { expect, it } from "vitest";
import type { Lang } from "@/i18n/dictionaries";
import * as legal from "@/i18n/legal";
import { privacy, PRIVACY_HOSTING_REGION, PRIVACY_LATEST_BACKUP_RETENTION } from "@/i18n/legal";
import { renderInLanguage } from "@/test/renderInLanguage";
import { PrivacyContent } from "./PrivacyContent";
import { TermsContent } from "./TermsContent";

const EMAIL = "arpan@creneaulibre.ca";
/** Seven digits or more, whatever separates them. */
const PHONE_NUMBER = /(?:\d[\s\u00a0().-]*){7,}/;

const heading = (name: string, level: number) =>
  screen.getByRole("heading", { name, level });

/** Section under the given heading. */
const section = (title: string) => heading(title, 2).parentElement!;

function expectContactLinks() {
  const links = within(screen.getByRole("article")).getAllByRole("link", {
    name: EMAIL,
  });
  for (const link of links) {
    expect(link).toHaveAttribute("href", `mailto:${EMAIL}`);
  }
}

const EXPECTED_INTRO: Record<Lang, string> = {
  "fr": "Cette politique explique quels renseignements personnels CréneauLibre recueille, à quoi ils servent, qui les traite et comment exercer vos droits, conformément à la Loi 25 du Québec et à la Loi canadienne anti-pourriel (LCAP).",
  "en": "This policy explains what personal information CréneauLibre collects, what it is used for, who processes it and how to exercise your rights, in accordance with Quebec's Law 25 and Canada's Anti-Spam Legislation (CASL)."
};

type ExpectedPolicy = {
  lang: Lang;
  title: string;
  updated: string;
  sections: [title: string, texts: string[]][];
};
const PRIVACY: ExpectedPolicy[] = [
  {
    "lang": "fr",
    "title": "Politique de confidentialité",
    "updated": "Dernière mise à jour : 2 janvier 2027",
    "sections": [
      [
        "Responsable de la protection des renseignements personnels",
        [
          "CréneauLibre est exploité par Arpan Nath, qui agit aussi à titre de responsable de la protection des renseignements personnels au sens de la Loi 25.",
          "Nom : Arpan Nath",
          "Courriel : arpan@creneaulibre.ca",
          "Lieu : Québec, Canada"
        ]
      ],
      [
        "Renseignements recueillis",
        [
          "Nous recueillons les renseignements suivants :",
          "Clinique : nom de la clinique, identifiant de sa page publique d'inscription, fuseau horaire, adresse courriel de contact (celle fournie lors de la création du compte), adresse et numéro de téléphone facultatifs, date de création, indication qu'il s'agit ou non d'une clinique de démonstration, et code secret de l'abonnement à son calendrier.",
          "Abonnement et facturation : identifiants du client et de l'abonnement chez Stripe, forfait et état de l'abonnement, date de fin de l'essai gratuit, date de fin de la période en cours et date du dernier événement Stripe appliqué.",
          "Comptes d'utilisateur : adresse courriel, mot de passe haché, clinique associée, rôle dans la clinique (propriétaire ou membre de l'équipe) et date de création du compte.",
          "Invitations à rejoindre une équipe : adresse courriel de la personne invitée, rôle proposé, clinique, code secret de l'invitation, état de l'invitation, dates de création, d'acceptation et d'expiration.",
          "Services : nom, durée, prix facultatif, clinique associée et date de création de chaque service.",
          "Créneaux publiés : service, nom du praticien, date et heure de début et de fin, état du créneau, dates de création et de modification et, si une personne de la liste d'attente obtient le créneau, lien avec son inscription. Lorsqu'une clinique importe un calendrier sans indiquer de praticien, le titre de l'événement est enregistré comme nom du praticien ; ce titre peut contenir le nom ou le numéro de téléphone d'un patient.",
          "Patients et clients inscrits à une liste d'attente : nom, adresse courriel ou numéro de téléphone (ou les deux), clinique, service choisi, canaux de notification choisis, état de l'inscription et date de l'inscription.",
          "Preuves de consentement : date et heure du premier consentement et du consentement pour chaque canal (SMS et courriel), origine du consentement (formulaire public ou confirmation par la clinique), version du texte présenté et, lorsque la clinique a confirmé le consentement, identifiant du compte qui l'a confirmé.",
          "Désinscriptions et réactivation : date et heure de la désinscription des SMS et de la désinscription des courriels de la clinique, information permettant de ne pas révéler une désinscription des SMS aux autres cliniques, et code secret du lien de désinscription des courriels. Lorsque nous recevons une réponse STOP ou START par SMS, un signalement de Twilio indiquant que le destinataire s'est désinscrit des SMS, ou une demande de désinscription des courriels, nous enregistrons temporairement le type de demande, le numéro de téléphone ou l'adresse courriel, la date de réception et, au besoin, la clinique ou l'inscription concernée. Nous ne conservons pas le texte des réponses SMS.",
          "Offres et suivi des messages : lien entre chaque créneau offert et l'inscription à laquelle il est offert, code secret du lien permettant d'obtenir le créneau, état de l'offre, dates d'envoi, d'expiration et d'obtention du créneau ; pour chaque message, le canal, l'état de l'envoi, le nombre de tentatives, les dates des tentatives et de la livraison, l'identifiant du message chez le fournisseur et les codes d'erreur éventuels ; historique des SMS remis au fournisseur, lié à l'inscription, avec la date et l'heure.",
          "Journal d'audit : adresse courriel, identifiant et rôle de la personne qui effectue une action dans la clinique, type d'action, élément concerné, date et détails de l'action, notamment l'adresse courriel des membres de l'équipe invités ou retirés. Ces renseignements y sont conservés à des fins de traçabilité, même après la suppression du compte d'un membre de l'équipe.",
          "Données techniques : identifiants internes reliant ces renseignements entre eux et dates techniques nécessaires au traitement. Nous utilisons aussi l'adresse IP des requêtes, en mémoire, pour limiter le nombre de requêtes ; elle n'est pas enregistrée dans notre base de données.",
          "Cookie et stockage dans votre navigateur : un cookie de session contient les identifiants du compte et de la clinique, le rôle et des dates de validité, pour maintenir la connexion au tableau de bord (24 heures au maximum). Le navigateur peut aussi conserver le choix de la langue et du thème d'affichage.",
          "Démonstration : données fictives créées pour la clinique de démonstration, ainsi que les renseignements que le visiteur y ajoute ou y modifie, qui peuvent appartenir aux mêmes catégories que celles décrites ci-dessus. La démonstration n'envoie aucun SMS ni aucun courriel. Nous comptons aussi le nombre de démonstrations ouvertes chaque jour, sans renseignement permettant d'identifier les visiteurs."
        ]
      ],
      [
        "Utilisation des renseignements",
        [
          "Les renseignements des personnes inscrites à une liste d'attente servent strictement à :",
          "leur envoyer des alertes lorsqu'un créneau annulé se libère ;",
          "gérer la liste d'attente de la clinique ;",
          "conserver la preuve de leur consentement et respecter leurs désinscriptions ;",
          "suivre l'envoi et la livraison des messages ;",
          "calculer des statistiques sur l'utilisation du service.",
          "Les renseignements des comptes permettent aux cliniques et à leur équipe d'utiliser ces fonctions.",
          "Nous ne vendons aucun renseignement personnel et nous n'en transmettons aucun à des tiers à des fins de prospection ou de marketing.",
          "Certains de ces renseignements sont transmis aux fournisseurs de services énumérés ci-dessous afin de faire fonctionner le service."
        ]
      ],
      [
        "Fournisseurs de services",
        [
          "Pour faire fonctionner le service, nous faisons appel aux fournisseurs suivants, chacun pour un rôle précis :",
          "Railway : hébergement de l'application et de la base de données MySQL.",
          "Cloudflare : DNS et acheminement des courriels.",
          "Twilio : envoi des SMS, suivi de leur livraison et réception des réponses de désinscription et de réactivation.",
          "Resend : envoi des courriels transactionnels.",
          "Stripe : facturation des cliniques. Notre base de données conserve les identifiants du client et de l'abonnement chez Stripe, et non les numéros de carte de crédit.",
          "Les données de CréneauLibre (application et base de données) sont hébergées par Railway à Amsterdam, aux Pays-Bas. Nos fournisseurs Twilio (SMS), Resend (courriels) et Stripe (paiements) peuvent traiter des renseignements aux États-Unis. Cloudflare peut traiter ou conserver des renseignements dans différents pays, selon ses propres pratiques.",
          "Une clinique peut s'abonner à son calendrier CréneauLibre depuis une application de calendrier, au moyen d'une adresse secrète. Toute personne ou application qui possède cette adresse peut consulter le nom de la clinique, son fuseau horaire et, pour chaque créneau réservé, offert ou obtenu, le service, les heures de début et de fin, le statut et le nom du praticien. Ce calendrier ne reprend pas les coordonnées enregistrées dans la liste d'attente. Toutefois, si la clinique a importé un calendrier et que le titre d'un événement contenait le nom ou le numéro de téléphone d'un patient, ce titre peut apparaître comme nom du praticien."
        ]
      ],
      [
        "Conservation des renseignements",
        [
          "La durée de conservation dépend du type de clinique :",
          "Cliniques : les renseignements personnels sont conservés tant que le compte de la clinique est actif ou jusqu'à ce qu'une demande de suppression soit présentée.",
          "Cliniques de démonstration : une tâche automatique supprime de la base de données les cliniques de démonstration créées depuis plus de 24 heures, ainsi que les renseignements qui leur sont liés (comptes, listes d'attente, créneaux, offres, messages et journal d'audit). La suppression n'a pas lieu exactement après 24 heures : elle se fait lors du passage de cette tâche et, si elle échoue, elle est reprise plus tard. Les demandes de désinscription ou de réactivation encore en attente restent enregistrées jusqu'à leur traitement. Le nombre quotidien de démonstrations ouvertes, qui ne contient aucun renseignement personnel, est conservé. Des copies antérieures peuvent subsister dans les sauvegardes et chez les fournisseurs.",
          "Journaux techniques : les journaux techniques de l'application hébergés par Railway sont conservés par Railway pendant une durée qui dépend du forfait utilisé, actuellement 7 jours.",
          "Sauvegardes : Nos sauvegardes chiffrées de la base de données sont conservées 30 jours, puis supprimées automatiquement ; la plus récente est conservée jusqu'à ce qu'une nouvelle la remplace.",
          "Fournisseurs : Twilio conserve par défaut les SMS et leurs enregistrements jusqu'à ce que leur suppression soit demandée ; ils sont accessibles dans ses journaux de messages pendant 13 mois par défaut, puis dans ses archives. Resend conserve, sur ses forfaits Free, Pro et Scale, les courriels et les journaux d'envoi pendant 30 jours. Cloudflare et nos autres fournisseurs conservent certaines données techniques, qui peuvent comprendre des adresses IP, selon leurs propres politiques de conservation.",
          "Lorsqu'une clinique retire une personne de sa liste d'attente, l'inscription est marquée comme annulée, mais ses renseignements restent enregistrés. Les désinscriptions sont enregistrées avec les inscriptions à une liste d'attente : la suppression complète de toutes les inscriptions d'une personne, par exemple avec la suppression d'une clinique, peut aussi supprimer l'enregistrement de sa désinscription. Twilio conserve sa propre liste pour les SMS.",
          "Les demandes de désinscription et de réactivation en attente de traitement sont supprimées de la file d'attente après leur traitement. Une demande que le service ne reconnaît pas y reste jusqu'à son examen par un administrateur."
        ]
      ],
      [
        "Consentement et désinscription",
        [
          "Le consentement est demandé séparément pour chaque canal, SMS et courriel. Lorsqu'une personne s'inscrit elle-même en ligne, elle coche une case pour chaque canal choisi ; aucune case n'est cochée d'avance.",
          "Lorsqu'une clinique ajoute elle-même un patient à sa liste d'attente, elle doit attester, pour chaque moyen de contact saisi, que ce patient a accepté de recevoir des messages de la clinique par ce canal au sujet des places libérées. La clinique est responsable d'obtenir ce consentement avant l'ajout.",
          "Vous pouvez retirer votre consentement à tout moment : répondez STOP à un SMS pour ne plus recevoir de SMS de CréneauLibre, pour toutes les cliniques qui utilisent ce service, ou utilisez le lien de désinscription présent dans chaque courriel pour ne plus recevoir les courriels de cette clinique. La désinscription d'un canal ne s'applique pas à l'autre. La clinique ne peut pas annuler votre désinscription ni réactiver un canal dont vous vous êtes désinscrit.",
          "Une clinique peut voir le statut « SMS indisponible » pour une inscription à sa liste d'attente, sans en connaître la raison. Aucun SMS n'est envoyé pour cette inscription tant que ce statut s'applique. Les courriels restent possibles si la personne y a consenti et ne s'en est pas désinscrite.",
          "Si vous changez d'avis, envoyez START depuis le même numéro de téléphone au numéro de CréneauLibre (+1 438 839-7626). Cette demande lève la désinscription des SMS pour toutes les cliniques, à condition d'être reçue après votre dernière désinscription. Vous recevez de nouveau des SMS seulement pour les inscriptions où le SMS est un canal choisi et où un consentement aux SMS a déjà été enregistré. START ne crée pas de consentement pour une inscription qui n'en avait pas.",
          "START ne réactive pas les courriels. Si vous vous êtes désinscrit des courriels d'une clinique, le service ne permet pas de les réactiver."
        ]
      ],
      [
        "Vos droits",
        [
          "Conformément à la Loi 25 et à la LCAP, vous disposez en tout temps des droits suivants :",
          "Accès : demander quels renseignements nous détenons à votre sujet et en obtenir une copie.",
          "Rectification : faire corriger un renseignement inexact ou incomplet.",
          "Suppression : demander la suppression de vos renseignements.",
          "Retrait du consentement : vous désinscrire d'un canal (STOP pour les SMS, dans toutes les cliniques utilisant ce service ; lien de désinscription pour les courriels de la clinique concernée) ou demander à la clinique de vous retirer de la liste d'attente.",
          "Pour exercer ces droits, adressez-vous à votre clinique ou écrivez à arpan@creneaulibre.ca. Pour ne plus recevoir de SMS, vous pouvez aussi répondre STOP à l'un de nos messages.",
          "Vous pouvez également porter plainte auprès de la Commission d'accès à l'information du Québec (CAI)."
        ]
      ],
      [
        "Nous joindre",
        [
          "Pour toute question sur cette politique ou sur vos renseignements personnels, écrivez à Arpan Nath à arpan@creneaulibre.ca."
        ]
      ]
    ]
  },
  {
    "lang": "en",
    "title": "Privacy Policy",
    "updated": "Last updated: January 2, 2027",
    "sections": [
      [
        "Privacy officer",
        [
          "CréneauLibre is operated by Arpan Nath, who also acts as the person in charge of the protection of personal information (privacy officer) under Law 25.",
          "Name: Arpan Nath",
          "Email: arpan@creneaulibre.ca",
          "Location: Québec, Canada"
        ]
      ],
      [
        "Information we collect",
        [
          "We collect the following information:",
          "Clinic: clinic name, identifier of its public sign-up page, time zone, contact email address (the one provided when the account was created), optional address and phone number, creation date, whether it is a demo clinic, and the secret code for subscribing to its calendar.",
          "Subscription and billing: Stripe customer and subscription identifiers, subscription plan and status, end date of the free trial, end date of the current period and date of the last applied Stripe event.",
          "User accounts: email address, hashed password, associated clinic, role in the clinic (owner or staff) and account creation date.",
          "Invitations to join a team: email address of the invited person, proposed role, clinic, secret invitation code, invitation status, and creation, acceptance and expiration dates.",
          "Services: name, duration, optional price, associated clinic and creation date of each service.",
          "Published slots: service, practitioner name, start and end date and time, slot status, creation and modification dates and, if someone on the waitlist gets the slot, a link to their registration. When a clinic imports a calendar without specifying a practitioner, the event title is stored as the practitioner name; this title may contain a patient's name or phone number.",
          "Patients and clients on a waitlist: name, email address or phone number (or both), clinic, chosen service, chosen notification channels, registration status and registration date.",
          "Proof of consent: date and time of the first consent and of the consent for each channel (text message and email), source of the consent (public form or confirmation by the clinic), version of the text shown and, when the clinic confirmed the consent, identifier of the account that confirmed it.",
          "Unsubscribing and reactivating: date and time of unsubscribing from text messages and from the clinic's emails, information that prevents a text message opt-out from being revealed to other clinics, and the secret code of the email unsubscribe link. When we receive a STOP or START reply by text message, a report from Twilio indicating that the recipient has unsubscribed from text messages, or a request to unsubscribe from emails, we temporarily record the type of request, the phone number or email address, the date received and, where needed, the clinic or registration concerned. We do not store the text of text message replies.",
          "Offers and message tracking: link between each offered slot and the registration it is offered to, secret code of the link used to get the slot, offer status, the dates the offer was sent, expires and was claimed; for each message, the channel, sending status, number of attempts, dates of attempts and delivery, the message identifier at the provider and any error codes; history of text messages handed to the provider, linked to the registration, with the date and time.",
          "Audit log: email address, identifier and role of the person who performs an action in the clinic, type of action, item concerned, date and details of the action, including the email address of team members who were invited or removed. This information is kept there for traceability, even after a team member's account is removed.",
          "Technical data: internal identifiers linking this information together and technical dates needed for processing. We also use the IP address of requests, in memory, to limit the number of requests; it is not stored in our database.",
          "Cookie and browser storage: a session cookie contains the account and clinic identifiers, the role and validity dates, to keep you signed in to the dashboard (24 hours at most). The browser may also store your choice of language and display theme.",
          "Demo: fictitious data created for the demo clinic, as well as information that the visitor adds or changes there, which may fall into the same categories as those described above. The demo does not send any text message or email. We also count the number of demos opened each day, without information identifying the visitors."
        ]
      ],
      [
        "How we use it",
        [
          "Information about people on a waitlist is used strictly to:",
          "send them alerts when a cancelled slot opens up;",
          "manage the clinic's waitlist;",
          "keep proof of their consent and honor their opt-outs;",
          "track the sending and delivery of messages;",
          "calculate statistics on the use of the service.",
          "Account information lets clinics and their teams use these features.",
          "We do not sell any personal information, and we do not share it with third parties for prospecting or marketing.",
          "Some of this information is transmitted to the service providers listed below in order to operate the service."
        ]
      ],
      [
        "Service providers",
        [
          "To run the service, we rely on the following providers, each for a specific role:",
          "Railway: hosting of the application and the MySQL database.",
          "Cloudflare: DNS and email routing.",
          "Twilio: SMS delivery, delivery tracking and receipt of unsubscribe and reactivation replies.",
          "Resend: transactional emails.",
          "Stripe: clinic billing. Our database stores the Stripe customer and subscription identifiers, not credit card numbers.",
          "CréneauLibre's data (application and database) is hosted by Railway in Amsterdam, the Netherlands. Our providers Twilio (text messages), Resend (email) and Stripe (payments) may process information in the United States. Cloudflare may process or store information in different countries, in accordance with its own practices.",
          "A clinic can subscribe to its CréneauLibre calendar from a calendar application, using a secret address. Anyone or any application with this address can view the clinic name, its time zone and, for each booked, open or claimed slot, the service, start and end times, status and practitioner name. This calendar does not include the contact details stored in the waitlist. However, if the clinic imported a calendar and an event title contained a patient's name or phone number, that title may appear as the practitioner name."
        ]
      ],
      [
        "Data retention",
        [
          "How long we keep information depends on the type of clinic:",
          "Clinics: personal information is kept for as long as the clinic's account is active or until a deletion request is submitted.",
          "Demo clinics: an automatic task deletes from the database demo clinics created more than 24 hours ago, along with the information linked to them (accounts, waitlists, slots, offers, messages and audit log). Deletion does not happen exactly after 24 hours: it takes place when this task runs and, if it fails, it is tried again later. Unsubscribe or reactivation requests that are still pending remain stored until they are processed. The daily count of demos opened, which contains no personal information, is kept. Earlier copies may remain in backups and with service providers.",
          "Technical logs: Railway keeps the application's technical logs for a period that depends on the plan used, currently 7 days.",
          "Backups: Our encrypted database backups are kept for 30 days and then deleted automatically; the most recent one is kept until a newer one replaces it.",
          "Service providers: by default, Twilio keeps text messages and their records until deletion is requested; they are available in its message logs for 13 months by default, and then in its archives. On its Free, Pro and Scale plans, Resend keeps emails and sending logs for 30 days. Cloudflare and our other providers keep certain technical data, which may include IP addresses, in accordance with their own retention policies.",
          "When a clinic removes someone from its waitlist, the registration is marked as cancelled, but the person's information remains stored. Opt-outs are recorded with waitlist registrations: completely deleting all of a person's registrations, for example when a clinic is deleted, may also delete the record of their opt-out. Twilio keeps its own list for text messages.",
          "Unsubscribe and reactivation requests waiting to be processed are deleted from the queue after they are processed. A request that the service does not recognize remains there until an administrator reviews it."
        ]
      ],
      [
        "Consent and unsubscribing",
        [
          "Consent is requested separately for each channel, text message (SMS) and email. When people sign up online themselves, they check one box for each channel they choose; no box is checked in advance.",
          "When a clinic adds a patient to its waitlist itself, it must attest, for each contact method entered, that the patient agreed to receive messages from the clinic through that channel about freed-up slots. The clinic is responsible for obtaining this consent before adding the patient.",
          "You can withdraw your consent at any time: reply STOP to a text message to stop receiving text messages from CréneauLibre, for every clinic that uses this service, or use the unsubscribe link in every email to stop receiving emails from that clinic. Unsubscribing from one channel does not apply to the other. The clinic cannot reverse your opt-out or reactivate a channel you unsubscribed from.",
          "A clinic may see the status “SMS unavailable” for a registration on its waitlist, without knowing the reason. No text message is sent for this registration for as long as this status applies. Emails remain possible if the person consented to them and has not unsubscribed from them.",
          "If you change your mind, send START from the same phone number to the CréneauLibre number (+1 438 839-7626). This request lifts the text message opt-out for every clinic, provided it is received after your last opt-out. You will receive text messages again only for registrations where text message is a chosen channel and consent to text messages was already recorded. START does not create consent for a registration that had none.",
          "START does not reactivate emails. If you unsubscribed from a clinic's emails, the service does not allow you to reactivate them."
        ]
      ],
      [
        "Your rights",
        [
          "In accordance with Law 25 and CASL, you have the following rights at any time:",
          "Access: find out what information we hold about you and get a copy of it.",
          "Rectification: have inaccurate or incomplete information corrected.",
          "Deletion: have your information deleted.",
          "Withdrawal of consent: unsubscribe from a channel (STOP for text messages, for every clinic using this service; unsubscribe link for that clinic's emails) or ask the clinic to remove you from the waitlist.",
          "To exercise these rights, contact your clinic or write to arpan@creneaulibre.ca. To stop receiving text messages, you can also reply STOP to any of them.",
          "You also have the right to file a complaint with Quebec's Commission d'accès à l'information (CAI)."
        ]
      ],
      [
        "Contact us",
        [
          "For any question about this policy or your personal information, write to Arpan Nath at arpan@creneaulibre.ca."
        ]
      ]
    ]
  }
];

/** Compares the whole rendered policy, so that missing or changed details fail. */
it.each(PRIVACY)("shows the privacy policy ($lang)", (expected) => {
  renderInLanguage(expected.lang, <PrivacyContent />);
  expect(heading(expected.title, 1)).toBeVisible();
  expect(screen.getByText(expected.updated)).toBeVisible();
  const intro = privacy[expected.lang].intro;
  expect(
    heading(expected.title, 1).nextElementSibling?.nextElementSibling?.textContent,
  ).toBe(EXPECTED_INTRO[expected.lang]);
  expect(intro).toBe(EXPECTED_INTRO[expected.lang]);
  expect(
    Array.from(
      screen.getByRole("article").querySelectorAll("h2"),
      (item) => item.textContent,
    ),
  ).toEqual(expected.sections.map(([title]) => title));
  for (const [title, texts] of expected.sections) {
    const items = section(title).querySelectorAll("p, li");
    expect(Array.from(items, (item) => item.textContent)).toEqual(texts);
  }
  expectContactLinks();
  // The only phone number published is the public SMS number of CréneauLibre.
  const text = screen.getByRole("article").textContent ?? "";
  expect(text).toContain("+1 438 839-7626");
  expect(text.replace("+1 438 839-7626", "")).not.toMatch(PHONE_NUMBER);
});

const TERMS: {
  lang: Lang;
  title: string;
  updated: string;
  sections: [title: string, texts: (string | RegExp)[]][];
}[] = [
  {
    lang: "fr",
    title: "Conditions d'utilisation",
    updated: "Dernière mise à jour : décembre 2026",
    sections: [
      ["Le service", ["liste d'attente", "créneaux annulés"]],
      [
        "Essai gratuit et forfaits",
        [
          "essai gratuit de 14 jours",
          "Forfait Solo – 29 $ CA / mois",
          "Forfait Clinique – 49 $ CA / mois",
          "annuler votre abonnement en tout temps dans le portail de facturation Stripe",
        ],
      ],
      [
        "Responsabilités de la clinique",
        ["Loi 25", "LCAP", "consentement valide", "désinscription", "créneaux exacts"],
      ],
      ["Utilisation acceptable", ["pourriels", "illégaux", "abuser"]],
      [
        "Disponibilité et limitation de responsabilité",
        ["« tel quel »", "rendez-vous manqués", "SMS", "dommages indirects"],
      ],
      ["Droit applicable", ["province de Québec, au Canada"]],
      ["Nous joindre", [EMAIL]],
    ],
  },
  {
    lang: "en",
    title: "Terms of Service",
    updated: "Last updated: December 2026",
    sections: [
      ["The service", ["waitlist", "cancelled appointment slot alert"]],
      [
        "Free trial and plans",
        [
          "14-day free trial",
          "Solo plan – $29 CAD / month",
          "Clinic plan (Clinique) – $49 CAD / month",
          "cancel your subscription at any time in the Stripe billing portal",
        ],
      ],
      [
        "Clinic responsibilities",
        ["Law 25", "CASL", "valid consent", "opt-outs", "accurate"],
      ],
      ["Acceptable use", ["spam", "unlawful", "abuse"]],
      [
        "Availability and limitation of liability",
        ["“as is”", "missed bookings", "SMS delays", "indirect damages"],
      ],
      ["Governing law", ["Province of Québec, Canada"]],
      ["Contact us", [EMAIL]],
    ],
  },
];

it.each(TERMS)("shows the terms of service ($lang)", (expected) => {
  renderInLanguage(expected.lang, <TermsContent />);
  expect(heading(expected.title, 1)).toBeVisible();
  expect(screen.getByText(expected.updated)).toBeVisible();
  for (const [title, texts] of expected.sections) {
    for (const text of texts) expect(section(title)).toHaveTextContent(text);
  }
  expectContactLinks();
});

/** Consent wording: do not change without Arpan's approval. */
const PRIVACY_CONSENT: {
  lang: Lang;
  updated: string;
  title: string;
  paragraphs: string[];
  /** Title of the section that follows. */
  next: string;
}[] = [
  {
    lang: "fr",
    updated: "Dernière mise à jour : 2 janvier 2027",
    title: "Consentement et désinscription",
    paragraphs: [
  "Le consentement est demandé séparément pour chaque canal, SMS et courriel. Lorsqu'une personne s'inscrit elle-même en ligne, elle coche une case pour chaque canal choisi ; aucune case n'est cochée d'avance.",
  "Lorsqu'une clinique ajoute elle-même un patient à sa liste d'attente, elle doit attester, pour chaque moyen de contact saisi, que ce patient a accepté de recevoir des messages de la clinique par ce canal au sujet des places libérées. La clinique est responsable d'obtenir ce consentement avant l'ajout.",
  "Vous pouvez retirer votre consentement à tout moment : répondez STOP à un SMS pour ne plus recevoir de SMS de CréneauLibre, pour toutes les cliniques qui utilisent ce service, ou utilisez le lien de désinscription présent dans chaque courriel pour ne plus recevoir les courriels de cette clinique. La désinscription d'un canal ne s'applique pas à l'autre. La clinique ne peut pas annuler votre désinscription ni réactiver un canal dont vous vous êtes désinscrit.",
  "Une clinique peut voir le statut « SMS indisponible » pour une inscription à sa liste d'attente, sans en connaître la raison. Aucun SMS n'est envoyé pour cette inscription tant que ce statut s'applique. Les courriels restent possibles si la personne y a consenti et ne s'en est pas désinscrite.",
  "Si vous changez d'avis, envoyez START depuis le même numéro de téléphone au numéro de CréneauLibre (+1 438 839-7626). Cette demande lève la désinscription des SMS pour toutes les cliniques, à condition d'être reçue après votre dernière désinscription. Vous recevez de nouveau des SMS seulement pour les inscriptions où le SMS est un canal choisi et où un consentement aux SMS a déjà été enregistré. START ne crée pas de consentement pour une inscription qui n'en avait pas.",
  "START ne réactive pas les courriels. Si vous vous êtes désinscrit des courriels d'une clinique, le service ne permet pas de les réactiver."
],
    next: "Vos droits",
  },
  {
    lang: "en",
    updated: "Last updated: January 2, 2027",
    title: "Consent and unsubscribing",
    paragraphs: [
  "Consent is requested separately for each channel, text message (SMS) and email. When people sign up online themselves, they check one box for each channel they choose; no box is checked in advance.",
  "When a clinic adds a patient to its waitlist itself, it must attest, for each contact method entered, that the patient agreed to receive messages from the clinic through that channel about freed-up slots. The clinic is responsible for obtaining this consent before adding the patient.",
  "You can withdraw your consent at any time: reply STOP to a text message to stop receiving text messages from CréneauLibre, for every clinic that uses this service, or use the unsubscribe link in every email to stop receiving emails from that clinic. Unsubscribing from one channel does not apply to the other. The clinic cannot reverse your opt-out or reactivate a channel you unsubscribed from.",
  "A clinic may see the status “SMS unavailable” for a registration on its waitlist, without knowing the reason. No text message is sent for this registration for as long as this status applies. Emails remain possible if the person consented to them and has not unsubscribed from them.",
  "If you change your mind, send START from the same phone number to the CréneauLibre number (+1 438 839-7626). This request lifts the text message opt-out for every clinic, provided it is received after your last opt-out. You will receive text messages again only for registrations where text message is a chosen channel and consent to text messages was already recorded. START does not create consent for a registration that had none.",
  "START does not reactivate emails. If you unsubscribed from a clinic's emails, the service does not allow you to reactivate them."
],
    next: "Your rights",
  },
];

it.each(PRIVACY_CONSENT)(
  "pins the consent section of the privacy policy ($lang)",
  ({ lang, updated, title, paragraphs, next }) => {
    const { sections, updated: actualUpdated } = privacy[lang];
    expect(actualUpdated).toBe(updated);
    const index = sections.findIndex((item) => item.title === title);
    expect(sections[index]).toEqual({ title, blocks: paragraphs });
    expect(sections[index + 1].title).toBe(next);

    renderInLanguage(lang, <PrivacyContent />);
    // textContent, unlike toHaveTextContent, compares the whitespace exactly.
    expect(heading(privacy[lang].title, 1).nextElementSibling?.textContent).toBe(
      updated,
    );
    const rendered = section(title);
    expect(Array.from(rendered.children, (child) => child.textContent)).toEqual([
      title,
      ...paragraphs,
    ]);
    expect(rendered.nextElementSibling).toBe(section(next));
  },
);

const PRIVACY_WITHDRAWAL: {
  lang: Lang;
  title: string;
  term: string;
  text: string;
}[] = [
  {
    lang: "fr",
    title: "Vos droits",
    term: "Retrait du consentement",
    text: "vous désinscrire d'un canal (STOP pour les SMS, dans toutes les cliniques utilisant ce service ; lien de désinscription pour les courriels de la clinique concernée) ou demander à la clinique de vous retirer de la liste d'attente.",
  },
  {
    lang: "en",
    title: "Your rights",
    term: "Withdrawal of consent",
    text: "unsubscribe from a channel (STOP for text messages, for every clinic using this service; unsubscribe link for that clinic's emails) or ask the clinic to remove you from the waitlist.",
  },
];

it.each(PRIVACY_WITHDRAWAL)(
  "pins the right to withdraw consent in the privacy policy ($lang)",
  ({ lang, title, term, text }) => {
    const rights = privacy[lang].sections.find((item) => item.title === title);
    expect(rights?.blocks.flat()).toContainEqual({ term, text });

    renderInLanguage(lang, <PrivacyContent />);
    const items = within(section(title)).getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toContain(
      term + (lang === "fr" ? " : " : ": ") + text,
    );
  },
);


function allStrings(value: unknown, seen = new Set<unknown>()): string[] {
  if (typeof value === "string") return [value];
  if (typeof value !== "object" || value === null || seen.has(value)) return [];
  seen.add(value);
  return Object.values(value).flatMap((item) => allStrings(item, seen));
}

function hasVerificationMarker(text: string): boolean {
  const normalized = text
    .normalize("NFKD")
    .replace(/[\p{M}\p{Cf}]/gu, "")
    .toLowerCase();
  return /(?:^|[^\p{L}])(?:a[^\p{L}]*verifier|to[^\p{L}]*verify)(?:$|[^\p{L}])/u.test(
    normalized,
  );
}

it("contains no verification marker in any French or English legal text", () => {
  const strings = allStrings(legal);
  expect(strings).toContain(privacy.fr.title);
  expect(strings).toContain(privacy.en.title);
  expect(strings).toContain(legal.terms.fr.title);
  expect(strings).toContain(legal.terms.en.title);
  expect(strings.filter(hasVerificationMarker)).toEqual([]);
});

it("detects variants of the verification markers", () => {
  for (const marker of [
    "À VÉRIFIER",
    "à vérifier",
    "A VERIFIER",
    "À   VÉRIFIER",
    "à\u00a0vérifier",
    "à_vérifier",
    "AVÉRIFIER",
    "TO VERIFY",
    "to verify",
    "To-Verify",
    "ToVerify",
    "to\nverify",
  ]) {
    expect(hasVerificationMarker("Texte [" + marker + "] texte")).toBe(true);
  }
});

it.each([
  {
    lang: "fr" as const,
    consent: "Consentement et désinscription",
    retention: "Conservation des renseignements",
    unavailable:
      "Une clinique peut voir le statut « SMS indisponible » pour une inscription à sa liste d'attente, sans en connaître la raison. Aucun SMS n'est envoyé pour cette inscription tant que ce statut s'applique. Les courriels restent possibles si la personne y a consenti et ne s'en est pas désinscrite.",
    demo: "une tâche automatique supprime de la base de données les cliniques de démonstration créées depuis plus de 24 heures, ainsi que les renseignements qui leur sont liés (comptes, listes d'attente, créneaux, offres, messages et journal d'audit). La suppression n'a pas lieu exactement après 24 heures",
  },
  {
    lang: "en" as const,
    consent: "Consent and unsubscribing",
    retention: "Data retention",
    unavailable:
      "A clinic may see the status “SMS unavailable” for a registration on its waitlist, without knowing the reason. No text message is sent for this registration for as long as this status applies. Emails remain possible if the person consented to them and has not unsubscribed from them.",
    demo: "an automatic task deletes from the database demo clinics created more than 24 hours ago, along with the information linked to them (accounts, waitlists, slots, offers, messages and audit log). Deletion does not happen exactly after 24 hours",
  },
])("publishes the SMS number and START for resubscribing ($lang)", (c) => {
  renderInLanguage(c.lang, <PrivacyContent />);
  const text = section(c.consent).textContent ?? "";
  expect(text).toContain("+1 438 839-7626");
  expect(text).toMatch(/\bSTART\b/);
  expect(text).toContain(c.unavailable);
  expect(section(c.retention)).toHaveTextContent(c.demo);
});

it.each(["fr", "en"] as const)(
  "does not publish UNSTOP or YES as resubscribe keywords (%s)",
  (lang) => {
    renderInLanguage(lang, <PrivacyContent />);
    expect(screen.getByRole("article").textContent ?? "").not.toMatch(
      /\b(?:UNSTOP|YES)\b/i,
    );
    expect(
      allStrings(legal).filter((text) => /\b(?:UNSTOP|YES)\b/i.test(text)),
    ).toEqual([]);
  },
);

it.each([
  {
    lang: "fr" as const,
    providers: "Fournisseurs de services",
    retention: "Conservation des renseignements",
    hosting: "Les données de CréneauLibre (application et base de données) sont hébergées par Railway à Amsterdam, aux Pays-Bas. Nos fournisseurs Twilio (SMS), Resend (courriels) et Stripe (paiements) peuvent traiter des renseignements aux États-Unis.",
    rendered:
      "Sauvegardes : Nos sauvegardes chiffrées de la base de données sont conservées 30 jours, puis supprimées automatiquement ; la plus récente est conservée jusqu'à ce qu'une nouvelle la remplace.",
    backup:
      "Nos sauvegardes chiffrées de la base de données sont conservées 30 jours, puis supprimées automatiquement ; la plus récente est conservée jusqu'à ce qu'une nouvelle la remplace.",
    prefix:
      "Nos sauvegardes chiffrées de la base de données sont conservées 30 jours, puis supprimées automatiquement ; ",
  },
  {
    lang: "en" as const,
    providers: "Service providers",
    retention: "Data retention",
    hosting: "CréneauLibre's data (application and database) is hosted by Railway in Amsterdam, the Netherlands. Our providers Twilio (text messages), Resend (email) and Stripe (payments) may process information in the United States.",
    rendered:
      "Backups: Our encrypted database backups are kept for 30 days and then deleted automatically; the most recent one is kept until a newer one replaces it.",
    backup:
      "Our encrypted database backups are kept for 30 days and then deleted automatically; the most recent one is kept until a newer one replaces it.",
    prefix:
      "Our encrypted database backups are kept for 30 days and then deleted automatically; ",
  },
])("shows hosting and the exact backup retention sentence ($lang)", (c) => {
  expect(c.prefix + PRIVACY_LATEST_BACKUP_RETENTION[c.lang] + ".").toBe(c.backup);
  renderInLanguage(c.lang, <PrivacyContent />);
  const paragraphs = Array.from(
    section(c.providers).querySelectorAll("p"),
    (p) => p.textContent ?? "",
  );
  expect(paragraphs.some((p) => p.startsWith(c.hosting + " "))).toBe(true);
  const item = within(section(c.retention))
    .getAllByRole("listitem")
    .find((li) => li.textContent === c.rendered);
  expect(item).toBeDefined();
  expect(item!.textContent).toBe(c.rendered);
});

it.each([
  {
    lang: "fr" as const,
    providers: "Fournisseurs de services",
    hosting: "Les données de CréneauLibre (application et base de données) sont hébergées par Railway à Amsterdam, aux Pays-Bas. Nos fournisseurs Twilio (SMS), Resend (courriels) et Stripe (paiements) peuvent traiter des renseignements aux États-Unis.",
    cloudflare: "Cloudflare peut traiter ou conserver des renseignements dans différents pays, selon ses propres pratiques.",
    list: "Cloudflare : DNS et acheminement des courriels.",
  },
  {
    lang: "en" as const,
    providers: "Service providers",
    hosting: "CréneauLibre's data (application and database) is hosted by Railway in Amsterdam, the Netherlands. Our providers Twilio (text messages), Resend (email) and Stripe (payments) may process information in the United States.",
    cloudflare: "Cloudflare may process or store information in different countries, in accordance with its own practices.",
    list: "Cloudflare: DNS and email routing.",
  },
])("shows the exact hosting and provider location sentences ($lang)", (c) => {
  expect(PRIVACY_HOSTING_REGION[c.lang]).toBe(c.hosting);
  renderInLanguage(c.lang, <PrivacyContent />);
  const paragraphs = Array.from(
    section(c.providers).querySelectorAll("p"),
    (p) => p.textContent,
  );
  expect(paragraphs).toContain(c.hosting + " " + c.cloudflare);
  expect(
    within(section(c.providers))
      .getAllByRole("listitem")
      .map((item) => item.textContent),
  ).toContain(c.list);
  const hostingParagraphs = Array.from(
    screen.getByRole("article").querySelectorAll("p, li"),
    (item) => item.textContent ?? "",
  ).filter((text) => /Amsterdam|Pays-Bas|Netherlands/.test(text));
  expect(hostingParagraphs).toEqual([c.hosting + " " + c.cloudflare]);
});

it.each([
  {
    "lang": "fr",
    "title": "Utilisation des renseignements",
    "previous": "Les renseignements des comptes permettent aux cliniques et à leur équipe d'utiliser ces fonctions.",
    "text": "Nous ne vendons aucun renseignement personnel et nous n'en transmettons aucun à des tiers à des fins de prospection ou de marketing."
  },
  {
    "lang": "en",
    "title": "How we use it",
    "previous": "Account information lets clinics and their teams use these features.",
    "text": "We do not sell any personal information, and we do not share it with third parties for prospecting or marketing."
  }
])(
  "keeps the commitment not to sell personal information ($lang)",
  (c) => {
    const lang = c.lang as Lang;
    const blocks = privacy[lang].sections.find((s) => s.title === c.title)?.blocks;
    expect(blocks).toContain(c.text);
    renderInLanguage(lang, <PrivacyContent />);
    const paragraphs = Array.from(
      section(c.title).querySelectorAll("p"),
      (p) => p.textContent,
    );
    const index = paragraphs.indexOf(c.previous);
    expect(index).toBeGreaterThanOrEqual(0);
    expect(paragraphs[index + 1]).toBe(c.text);
  },
);
