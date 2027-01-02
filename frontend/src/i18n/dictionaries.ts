const fr = {
  /** Browser tab titles; the dashboard pages use the names of `nav`. */
  titles: {
    home: "Vos rendez-vous annulés trouvent preneur",
    login: "Espace professionnel",
    claim: "Réclamer un créneau",
    waitlist: "Liste d'attente",
    unsubscribe: "Désinscription",
    invite: "Rejoindre une équipe",
    privacy: "Politique de confidentialité",
    terms: "Conditions d'utilisation",
    notFound: "Page introuvable",
  },
  notFound: {
    title: "Cette page est introuvable",
    text: "L'adresse est peut-être incomplète, ou la page n'existe plus.",
    home: "Aller à l'accueil",
    patient:
      "Vous veniez d'un SMS ou d'un courriel de votre établissement ? Rouvrez le lien au complet depuis le message.",
  },
  /** Any page that crashed, including those of the patients. */
  pageError: {
    title: "Une erreur est survenue",
    text: "Cette page n'a pas pu s'afficher. Réessayez. Si le problème continue, revenez un peu plus tard.",
    retry: "Réessayer",
  },
  theme: {
    label: "Apparence",
    system: "Auto",
    light: "Clair",
    dark: "Sombre",
  },
  header: {
    home: "CréneauLibre, accueil",
    login: "Espace professionnel",
    trial: "Essai gratuit",
    skip: "Aller au contenu",
    dashboard: "Tableau de bord",
    language: "Langue",
  },
  footer: {
    label: "Pied de page",
    tagline:
      "Gestion de liste d'attente et alertes de créneaux annulés pour cliniques et salons.",
    links: "Informations légales et contact",
    privacy: "Politique de confidentialité",
    terms: "Conditions d'utilisation",
    copyright: "© 2026 CréneauLibre",
  },
  home: {
    title: "Un rendez-vous annulé trouve preneur tout seul.",
    intro:
      "CréneauLibre propose aussitôt chaque annulation à votre liste d'attente, par SMS ou courriel. La première personne qui répond obtient la place.",
    audience:
      "Pour les cliniques dentaires, de physiothérapie, d'ostéopathie et de chiropratique, ainsi que les salons.",
    register: "Créer mon compte",
    openDashboard: "Ouvrir mon tableau de bord",
    assurance1: "14 jours gratuits, sans carte de crédit",
    assurance2: "Rien à installer, ni pour vous ni pour vos clients",
    assurance3: "En français et en anglais",
    demoHint: "Clinique fictive déjà remplie. Aucune inscription requise.",
    previewTitle: "Exemple de journée",
    previewDay: "Mardi",
    previewBooked: "Réservé",
    previewCancelled: "Annulé à {time}",
    previewFilled: "Comblé",
    previewFilledBy: "Repris par {name} à {time}",
    previewServiceA: "Examen annuel",
    previewServiceB: "Nettoyage dentaire",
    previewServiceC: "Traitement de carie",
    previewServiceD: "Suivi d'orthodontie",
    previewSaved: "Revenu sauvé",
    clinicsTitle: "Moins d'appels pour votre équipe",
    clinicsText:
      "Plus besoin de joindre les gens un par un. Vous annulez le rendez-vous dans CréneauLibre, et la liste d'attente est prévenue.",
    patientsTitle: "Une place plus tôt pour vos clients",
    patientsText:
      "Un clic depuis le SMS ou le courriel suffit, sans compte à créer. Premier arrivé, premier servi, et jamais de double réservation.",
    howTitle: "Comment ça marche",
    step1Title: "Un rendez-vous est annulé",
    step1Text: "Vous libérez le créneau en deux clics dans CréneauLibre.",
    step2Title: "La liste d'attente est prévenue",
    step2Text:
      "Les personnes qui attendent ce service reçoivent un lien personnel par SMS ou courriel.",
    step3Title: "La première qui répond l'obtient",
    step3Text:
      "Le créneau lui est attribué. Les autres voient aussitôt qu'il n'est plus libre.",
    startTitle: "Ce qu'il vous faut pour commencer",
    startIntro:
      "Un nom d'établissement, un courriel et un mot de passe. Le reste se fait dans le tableau de bord, qui vous guide.",
    start1Title: "Inscrivez vos services",
    start1Text: "Un nom, une durée et, si vous le voulez, un prix.",
    start2Title: "Affichez votre code QR",
    start2Text:
      "L'affiche est prête à imprimer. Vos clients s'inscrivent eux-mêmes avec leur téléphone.",
    start3Title: "Ajoutez vos rendez-vous",
    start3Text:
      "Entrez-les un à un, ou importez le fichier .ics de votre calendrier.",
    faqTitle: "Questions fréquentes",
    faq: [
      {
        question: "Mes clients doivent-ils créer un compte ?",
        answer:
          "Non. Ils s'inscrivent avec leur nom et un courriel ou un numéro de cellulaire, puis acceptent une place à partir du lien reçu. Aucune application, aucun mot de passe.",
      },
      {
        question: "Que se passe-t-il si deux personnes répondent en même temps ?",
        answer:
          "Une seule obtient la place. L'autre voit aussitôt qu'elle est prise et garde son rang sur la liste d'attente.",
      },
      {
        question: "Dois-je changer de logiciel de rendez-vous ?",
        answer:
          "Non. Vous pouvez importer vos rendez-vous avec un fichier .ics et voir vos créneaux dans Google Agenda, Calendrier Apple ou Outlook. À savoir : c'est l'annulation faite dans CréneauLibre qui prévient la liste d'attente.",
      },
      {
        question: "Que se passe-t-il après les 14 jours d'essai ?",
        answer:
          "Vous choisissez un forfait pour continuer à offrir vos annulations. Rien n'est facturé sans votre accord, puisque l'essai ne demande pas de carte. Un abonnement s'annule en tout temps.",
      },
      {
        question: "Comment les renseignements de mes clients sont-ils traités ?",
        answer:
          "Ils servent seulement à gérer votre liste d'attente et à envoyer les alertes. Les personnes qui s'inscrivent en ligne donnent leur consentement, et nous ne vendons aucun renseignement.",
      },
    ],
    faqPrivacy: "Lire la politique de confidentialité",
    closingTitle: "Prêt pour votre prochaine annulation ?",
    closingText:
      "Créez votre compte maintenant et affichez votre code QR dès aujourd'hui.",
    closingContact: "Une question avant de commencer ? Écrivez-nous :",
    pricingTitle: "Tarifs",
    pricingIntro:
      "Commencez par 14 jours d'essai gratuit, sans carte de crédit. Vous choisissez un forfait ensuite.",
    trialBadge: "14 jours gratuits",
    planSoloFor: "Pour les professionnels qui travaillent seuls.",
    planSolo1: "Annulations offertes automatiquement par SMS et courriel",
    planSolo2: "Page d'inscription publique avec code QR",
    planSolo3: "Suivi des revenus sauvés chaque mois",
    planClinicFor: "Pour les cliniques et les salons avec une équipe.",
    planClinic1: "Horaire de plusieurs praticiens au même endroit",
    planClinic2: "Accès pour l'équipe, sans la facturation",
    planClinic3: "Calendrier partagé avec Google, Apple ou Outlook",
    planCta: "Commencer l'essai gratuit",
  },
  demo: {
    cta: "Essayer la démo (1 clic)",
    loginCta: "Essayer la démo sans compte",
    starting: "Préparation de la démo…",
    errorRateLimited:
      "Trop de démos ont été lancées depuis votre connexion. Patientez une minute, puis réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorSession:
      "La démo est prête, mais votre session n'a pas pu s'ouvrir. Vérifiez que votre navigateur accepte les témoins (cookies), puis réessayez.",
    errorGeneric:
      "La démo n'a pas pu démarrer. Réessayez dans un instant.",
  },
  auth: {
    title: "Espace professionnel",
    intro:
      "Gérez vos annulations et votre liste d'attente au même endroit.",
    trialNote: "14 jours d'essai gratuit, sans carte de crédit.",
    or: "ou",
    loading: "Chargement…",
    modes: "Connexion ou inscription",
    loginTab: "Connexion",
    registerTab: "Inscription",
    clinicName: "Nom de votre établissement",
    email: "Courriel",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    showPassword: "Afficher",
    hidePassword: "Masquer",
    loginSubmit: "Se connecter",
    loginLoading: "Connexion en cours…",
    registerSubmit: "Créer le compte",
    registerLoading: "Création du compte…",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    errorCredentials: "Courriel ou mot de passe incorrect.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous plutôt.",
    errorClinicTaken:
      "Un établissement est déjà inscrit sous ce nom. Choisissez un autre nom, par exemple en ajoutant votre quartier ou votre ville.",
    errorConflict:
      "Ces informations sont déjà utilisées par un autre compte. Modifiez le nom de votre établissement ou le courriel, ou connectez-vous.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    redirecting: "Ouverture du tableau de bord…",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
    errorSessionOpen:
      "Vos identifiants sont acceptés, mais votre session n'a pas pu s'ouvrir. Vérifiez votre connexion et que votre navigateur accepte les témoins (cookies), puis connectez-vous de nouveau.",
    sessionUnavailable:
      "Impossible de vérifier votre session. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  claim: {
    loading: "Chargement de votre offre…",
    title: "Une place s’est libérée pour vous",
    until: "Jusqu’à {time}",
    practitioner: "Avec {name}",
    firstCome: "Le premier oui l’obtient",
    expires: "Offre valable jusqu’au",
    countdownLabel: "Temps restant pour répondre",
    submit: "Prendre cette place",
    submitting: "Réservation en cours…",
    ignore:
      "Pas disponible\u00a0? Ignorez cette offre\u00a0: vous gardez votre rang sur la liste d’attente.",
    confirmedTitle: "C’est confirmé",
    addToCalendar: "Ajouter à mon calendrier (.ics)",
    openGoogleCalendar: "Ouvrir dans Google Agenda",
    newTab: "nouvel onglet",
    calendarTitle: "{service} – {clinic}",
    calendarDetails: "Praticien : {practitioner}\nÉtablissement : {clinic}",
    takenTitle: "Quelqu’un a répondu avant vous",
    takenText: "Cette place est déjà prise.",
    expiredTitle: "Cette offre a expiré",
    expiredText: "Le délai pour répondre est écoulé.",
    stillWaitingTitle: "Votre place sur la liste d’attente",
    stillWaitingText:
      "Si votre inscription est toujours active, vous gardez votre rang sur la liste d’attente et nous vous écrirons dès qu’une autre place se libère.",
    nothingToDo: "Vous n’avez rien à faire. Vous pouvez fermer cette page.",
    ineligibleTitle: "Cette offre n’est plus disponible pour vous",
    ineligibleText:
      "Votre inscription sur la liste d’attente a été annulée ou a déjà obtenu un créneau. Ce lien ne permet plus de prendre cette place.",
    ineligibleContact: "Contactez l'établissement si vous avez des questions.",
    ineligibleContactNamed: "Contactez {clinic} si vous avez des questions.",
    notFoundTitle: "Offre introuvable",
    notFoundText:
      "Vérifiez que le lien du SMS ou du courriel est complet, puis ouvrez-le de nouveau.",
    errorTitle: "Une erreur est survenue",
    errorLoadText:
      "Impossible d’afficher votre offre. Vérifiez votre connexion et réessayez.",
    errorClaimText:
      "Nous n’avons pas pu confirmer la réservation. Vérifiez votre connexion et réessayez.",
    unconfirmed:
      "Votre tentative précédente n’a pas pu être confirmée. La place est toujours offerte\u00a0: vous pouvez réessayer.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
    retry: "Réessayer",
  },
  publicWaitlist: {
    loading: "Chargement de la liste d'attente…",
    title: "Liste d'attente",
    intro:
      "Si un rendez-vous est annulé, vous recevez une alerte rapide avec un lien pour prendre la place. Aucun compte à créer.",
    clinic: "Établissement",
    service: "Service",
    servicePlaceholder: "Choisir un service",
    serviceOption: "{name} ({minutes} min)",
    patientName: "Nom complet",
    channel: "Me prévenir par",
    channelEmail: "Courriel",
    channelSms: "SMS",
    channelBoth: "Courriel et SMS",
    email: "Courriel",
    phone: "Téléphone",
    consentSms:
      "J'accepte de recevoir des alertes de {clinic} par SMS quand un créneau se libère. Je peux me désinscrire à tout moment en répondant STOP.",
    consentEmail:
      "J'accepte de recevoir des alertes de {clinic} par courriel quand un créneau se libère. Chaque courriel contient un lien de désinscription.",
    consentPrivacy: "Consultez notre",
    consentPrivacyLink: "politique de confidentialité",
    newTab: "nouvel onglet",
    submit: "M'inscrire à la liste d'attente",
    submitting: "Inscription en cours…",
    required: "Ce champ est requis.",
    serviceRequired: "Choisissez un service.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89. Au Canada et aux États-Unis, l'indicatif régional et les trois chiffres suivants ne peuvent pas commencer par 0 ou 1.",
    emailRejected:
      "Ce courriel n'a pas été accepté. Vérifiez-le, par exemple nom@exemple.ca.",
    phoneRejected:
      "Ce numéro de téléphone n'a pas été accepté. Vérifiez-le, par exemple 514 555-0199.",
    consentRequired:
      "Cochez cette case pour que l'établissement puisse vous prévenir.",
    consentRequiredNamed: "Cochez cette case pour que {clinic} puisse vous prévenir.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNotFound:
      "Cet établissement ou ce service est introuvable. Rechargez la page pour voir les services offerts.",
    errorNotFoundNamed: "Impossible de trouver {clinic} ou ce service. Rechargez la page pour voir les services offerts.",
    errorUncertain:
      "Nous n'avons pas pu confirmer votre inscription. Vérifiez votre connexion et réessayez : si elle est déjà enregistrée, nous vous le dirons.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
    reloadClinic: "Recharger la page",
    joinedTitle: "Vous êtes sur la liste d'attente",
    joinedTextEmail:
      "Si un créneau se libère, vous recevrez un courriel avec un lien pour le réclamer.",
    joinedTextSms:
      "Si un créneau se libère, vous recevrez un SMS avec un lien pour le réclamer.",
    joinedTextBoth:
      "Si un créneau se libère, vous recevrez un SMS et un courriel avec un lien pour le réclamer.",
    joinedNext:
      "Premier arrivé, premier servi : ouvrez le lien dès que vous le recevez. D'ici là, vous n'avez rien à faire.",
    alreadyTitle: "Vous êtes déjà sur la liste d'attente pour ce service",
    alreadyText:
      "Tout est en ordre : votre inscription est bien enregistrée. L'établissement vous préviendra si un créneau se libère.",
    alreadyTextNamed: "Tout est en ordre : votre inscription est bien enregistrée. {clinic} vous préviendra si un créneau se libère.",
    closedTitle: "La liste d'attente n'est pas encore ouverte",
    closedText:
      "{clinic} n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez {clinic}.",
    closedTextFallback: "L'établissement n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez l'établissement.",
    notFoundTitle: "Établissement introuvable",
    notFoundText:
      "Vérifiez que le lien est complet, ou demandez à votre établissement de vous l'envoyer de nouveau.",
    loadErrorTitle: "Une erreur est survenue",
    loadErrorText:
      "Impossible d'afficher la liste d'attente. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  unsubscribe: {
    loading: "Chargement de votre désinscription…",
    title: "Se désinscrire des courriels de {clinic} ?",
    text: "Vous ne recevrez plus de courriels de {clinic} au sujet des places libérées.",
    /** Replaces {clinic} when the API gives no name. */
    clinicFallback: "votre établissement",
    submit: "Confirmer la désinscription",
    submitting: "Désinscription en cours…",
    doneTitle: "Vous êtes désinscrit des courriels de {clinic}.",
    doneText: "Vous n'avez rien d'autre à faire. Vous pouvez fermer cette page.",
    /** Approved text: do not change without a green light. */
    recorded: "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cet établissement.",
    /** Same approved wording with the business name; requires a green light. */
    recordedNamed: "Votre demande est enregistrée. Vous ne recevrez plus de courriels de {clinic}.",
    notFoundTitle: "Lien non valide",
    notFoundText: "Ce lien de désinscription n'est pas valide ou a expiré.",
    errorTitle: "Une erreur est survenue",
    errorLoadText:
      "Impossible d'afficher cette page. Vérifiez votre connexion et réessayez.",
    errorSubmitText:
      "Nous n'avons pas pu confirmer votre désinscription. Vérifiez votre connexion et réessayez.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
    retry: "Réessayer",
  },
  dashboard: {
    loading: "Chargement du tableau de bord…",
    signedInAs: "Compte :",
    logout: "Déconnexion",
    loggingOut: "Déconnexion en cours…",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    listRefreshing: "Actualisation de la liste…",
    refreshFailed:
      "L'actualisation a échoué. Les listes affichées ne sont peut-être plus à jour.",
    loadFailed:
      "Impossible de charger le tableau de bord. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
    waitlistPeople: "Personnes inscrites",
    servicesOffered: "Services offerts",
    service: "Service",
    servicePlaceholder: "Choisir un service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Ajoutez d'abord un service dans la section Services.",
    optional: "facultatif",
    required: "Ce champ est requis.",
    errorSession: "Votre session a expiré. Reconnectez-vous.",
    errorForbidden: "Vous n'avez pas accès aux données de cet établissement.",
    errorSubscription:
      "Cette action exige un abonnement actif. Consultez la page Facturation.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
    errorBusyUncertain:
      "Service momentanément occupé. Vérifiez la liste pour éviter un doublon, puis réessayez dans quelques secondes.",
    /** After an edit, which cannot create a duplicate. */
    editBusy:
      "Service momentanément occupé. Vérifiez la liste, puis réessayez dans quelques secondes.",
    subscriptionPastDue:
      "Votre dernier paiement a échoué. Régularisez-le pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionCanceled:
      "Votre abonnement est annulé. Réabonnez-vous pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionTrialOver:
      "Votre essai gratuit est terminé. Choisissez un forfait pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionRequired:
      "Un abonnement actif est requis pour offrir vos annulations à la liste d'attente.",
    subscriptionLink: "Voir la facturation",
    errorUncertain:
      "Nous n'avons pas pu confirmer l'ajout. Vérifiez votre connexion, puis la liste avant de réessayer, pour éviter un doublon.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorConflict:
      "Cet ajout entre en conflit avec des données existantes. Vérifiez la liste et réessayez.",
    errorIneligible:
      "Ce patient ne peut pas être ajouté à la liste d'attente pour ce service.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    filterAll: "Tous",
    slotBooked: "Réservé",
    slotClaimed: "Repris",
    slotExpired: "Expiré",
    slotsEmpty: "Aucun créneau pour l'instant.",
    slotsEmptyHint:
      "Ajoutez vos rendez-vous à venir. Si l'un d'eux est annulé, la liste d'attente est prévenue aussitôt.",
    startTitle: "Pour bien commencer",
    startIntro: "Trois étapes, dans l'ordre que vous voulez.",
    startDone: "Terminé",
    startTodo: "À faire",
    startServices: "Indiquez vos services et leur prix",
    startServicesText:
      "Un premier service est déjà créé : modifiez-le et ajoutez les vôtres. Le prix sert à calculer vos revenus sauvés.",
    startServicesLink: "Voir mes services",
    startQr: "Invitez vos clients à s'inscrire",
    startQrText:
      "Imprimez l'affiche avec votre code QR, ou envoyez le lien de votre page.",
    startQrLink: "Voir mon code QR",
    startSlots: "Ajoutez vos rendez-vous",
    startSlotsText:
      "Utilisez « Ajouter un créneau » ci-dessous, ou importez le fichier .ics de votre calendrier.",
    startSlotsLink: "Importer un calendrier",
    cascadeNote:
      "Si les premiers clients ne répondent pas avant l'expiration de l'offre, la vague suivante de la liste d'attente est relancée automatiquement.",
    addingSlot: "Ajout du créneau…",
    slotAdded: "Le créneau est ajouté.",
    practitioner: "Praticien",
    startsAt: "Début",
    endsAt: "Fin",
    timeZoneHint:
      "Heure de Toronto (heure de l'Est), quel que soit le fuseau de votre appareil.",
    timeInvalid: "Entrez une date et une heure valides.",
    timeNonexistent:
      "Cette heure n'existe pas à Toronto : l'horloge avance d'une heure ce jour-là. Choisissez une autre heure.",
    timeAmbiguous:
      "Cette heure survient deux fois à Toronto : l'horloge recule d'une heure ce jour-là. Choisissez une autre heure.",
    endBeforeStart: "La fin doit être après le début.",
    back: "Retour",
    cancelling: "Annulation…",
    cancelDone: "Rendez-vous annulé : {details}.",
    offersNone: "Aucune offre envoyée : personne n'attend pour ce service.",
    offersOne: "{count} offre envoyée à la liste d'attente.",
    offersMany: "{count} offres envoyées à la liste d'attente.",
    cancelConflict:
      "Ce rendez-vous ne peut plus être annulé. Vérifiez son statut dans la liste.",
    cancelUncertain:
      "Nous n'avons pas pu confirmer l'annulation. Vérifiez votre connexion, puis le statut du créneau avant de réessayer.",
    cancelBusy:
      "Service momentanément occupé. Vérifiez le statut du créneau, puis réessayez dans quelques secondes.",
    offersLoading: "Chargement des offres…",
    offersEmpty: "Aucune offre pour ce créneau",
    offersFailed:
      "Impossible de charger les offres. Vérifiez votre connexion et réessayez.",
    offersNotFound:
      "Ce créneau est introuvable. Actualisez le tableau de bord.",
    offerPending: "En attente",
    offerClaimed: "Créneau obtenu",
    offerExpired: "Expirée",
    offerSuperseded: "Créneau déjà pris",
    removedPerson: "Personne retirée",
    offerSentAt: "Envoi : {date}",
    copyLink: "Copier le lien",
    copied: "Copié !",
    copyFailed:
      "La copie automatique n'a pas fonctionné. Sélectionnez le lien ci-dessous et copiez-le.",
    offerLink: "Lien de réclamation",
    openLink: "Ouvrir le lien",
    newTab: "nouvel onglet",
    publicLinkTitle: "Votre page d'inscription",
    publicLinkHeading: "Vos clients s'inscrivent eux-mêmes",
    publicLinkText:
      "Affichez ce code QR au comptoir ou partagez le lien : vos clients s'ajoutent à la liste d'attente sans vous appeler.",
    qrAlt: "Code QR menant à la liste d'attente de {clinic}",
    qrUnavailable:
      "Le code QR de votre établissement n'est pas disponible pour l'instant.",
    qrLoading: "Création du code QR…",
    qrFailed:
      "Le code QR n'a pas pu être créé. Le lien ci-dessous fonctionne quand même.",
    downloadSvg: "Télécharger SVG",
    downloadPng: "Télécharger PNG",
    downloadFailed:
      "Le téléchargement n'a pas fonctionné. Réessayez, ou choisissez l'autre format.",
    printPoster: "Imprimer l'affiche comptoir",
    posterTitle: "Un rendez\u2011vous se libère\u00a0?",
    posterText:
      "Scannez ce code pour recevoir une alerte SMS ou courriel dès qu'une place s'ouvre.",
    posterUrl: "Ou rendez-vous à cette adresse :",
    kpiTitle: "Vos résultats",
    kpiLoading: "Chargement des résultats…",
    kpiUnavailable: "Résultats indisponibles pour l'instant.",
    kpiRevenueHint: "Selon le prix de vos services.",
    waitlistEmpty: "Personne n'est en attente pour l'instant.",
    waitlistEmptyHint:
      "Partagez votre page d'inscription ou votre code QR : vos clients s'ajoutent eux-mêmes.",
    waitlistFinished: "Inscriptions terminées ({count})",
    waitlistWaiting: "En attente",
    waitlistNotified: "Prévenu",
    waitlistClaimed: "Créneau obtenu",
    waitlistCancelled: "Annulé",
    removeEntry: "Retirer de la liste",
    removeQuestion:
      "Retirer {name} de la liste d'attente ? Ses offres en cours ne seront plus valables.",
    removeConfirm: "Confirmer le retrait",
    removing: "Retrait en cours…",
    removeDone: "Retrait de la liste d'attente effectué : {name}.",
    removeNotFound:
      "Cette inscription est introuvable. La liste est en cours d'actualisation.",
    removeConflict:
      "Cette inscription a déjà obtenu un créneau ou a déjà été annulée. Vérifiez son statut dans la liste.",
    removeUncertain:
      "Nous n'avons pas pu confirmer le retrait. Vérifiez votre connexion, puis le statut du patient avant de réessayer.",
    /** After a removal or the confirmation of a consent. */
    patientBusy:
      "Service momentanément occupé. Vérifiez le statut du patient, puis réessayez dans quelques secondes.",
    addEntry: "Ajouter un patient",
    addingEntry: "Ajout du patient…",
    entryAdded: "Le patient est ajouté à la liste d'attente.",
    /** Approved texts, like attestEmail and doneTitle: see consentTexts.ts. */
    attestSms:
      "Je confirme que ce patient a accepté de recevoir des messages de {clinic} par SMS au sujet des places libérées.",
    attestEmail:
      "Je confirme que ce patient a accepté de recevoir des messages de {clinic} par courriel au sujet des places libérées.",
    attestRequired:
      "Cochez cette case pour confirmer le consentement du patient pour ce canal.",
    errorConsentRequired:
      "Le consentement du patient doit être confirmé pour chaque moyen de contact saisi.",
    consentList: "Consentement par canal",
    consentStatus: "{channel} : {status}",
    consentOkSms: "SMS autorisé",
    consentOkEmail: "Courriel autorisé",
    consentMissing: "Consentement manquant",
    consentOptedOutSms: "Désinscrit (STOP)",
    consentOptedOutEmail: "Désinscrit",
    smsOptOutScope: "S'applique à tous les établissements CréneauLibre",
    consentUnavailableSms: "SMS indisponible",
    consentUnavailableEmail: "Courriel indisponible",
    consentUnknown: "Statut inconnu",
    attestAction: "Confirmer le consentement",
    attesting: "Confirmation en cours…",
    attestDone: "Consentement confirmé ({channel}) : {name}.",
    attestConflict:
      "Ce consentement ne peut pas être confirmé pour l'instant. Vérifiez le statut du patient dans la liste avant de réessayer.",
    attestOptedOut:
      "Ce patient s'est désinscrit de ce canal : l'établissement ne peut pas le réactiver.",
    attestNoContact: "Ce patient n'a pas de coordonnée pour ce canal.",
    attestUnavailable: "Les SMS ne sont pas disponibles pour ce numéro.",
    attestInactive: "Cette inscription n'est plus active.",
    attestInvalidPhone:
      "Le numéro de téléphone enregistré pour ce patient est invalide. Pour le corriger, retirez cette inscription, puis ajoutez de nouveau le patient.",
    attestInvalidEmail:
      "Le courriel enregistré pour ce patient est invalide. Pour le corriger, retirez cette inscription, puis ajoutez de nouveau le patient.",
    attestUncertain:
      "Nous n'avons pas pu vérifier que le consentement est enregistré. Vérifiez votre connexion, puis le statut du patient avant de réessayer.",
    patientName: "Nom du patient",
    channel: "Prévenir par",
    channelSummary: "Prévenir par : {channel}",
    channelEmail: "Courriel",
    channelSms: "SMS",
    channelBoth: "Courriel et SMS",
    email: "Courriel",
    phone: "Téléphone",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89. Au Canada et aux États-Unis, l'indicatif régional et les trois chiffres suivants ne peuvent pas commencer par 0 ou 1.",
    emailRejected:
      "Ce courriel n'a pas été accepté. Vérifiez-le, par exemple nom@exemple.ca.",
    phoneRejected:
      "Ce numéro de téléphone n'a pas été accepté. Vérifiez-le, par exemple 514 555-0199.",
    servicesEmpty: "Aucun service pour l'instant.",
    addService: "Ajouter un service",
    addingService: "Ajout du service…",
    serviceAdded: "Le service est ajouté.",
    serviceEdit: "Modifier",
    serviceSave: "Enregistrer",
    serviceSaving: "Enregistrement…",
    serviceSaved: "Le service est modifié.",
    serviceKeep: "Fermer sans modifier",
    serviceName: "Nom du service",
    duration: "Durée en minutes",
    durationInvalid: "Entrez un nombre entier de minutes supérieur à 0.",
    minutes: "{count} min",
    price: "Prix ($ CA)",
    priceHint: "Sert à calculer vos revenus sauvés. Exemple : 85 ou 85,50.",
    priceInvalid: "Entrez un prix de 0 $ ou plus, par exemple 85 ou 85,50.",
    priceTooHigh: "Entrez un prix de 100 000 $ ou moins.",
    priceNone: "Prix non indiqué",
    slotOpen: "En offre",
    addSlot: "Ajouter un créneau",
    newSlotTitle: "Nouveau créneau",
    addSlotSubmit: "Ajouter le créneau",
    endComputed: "Calculée selon la durée du service ({count} min). Vous pouvez la modifier.",
    practitionerPicks: "Praticiens de l'établissement",
    weekPicker: "Choisir un jour",
    weekPrevious: "Semaine précédente",
    weekNext: "Semaine suivante",
    today: "Aujourd'hui",
    dayOffering: "en offre",
    dayBadgeOne: "{count} rdv",
    dayBadgeMany: "{count} rdv",
    dayCountOne: "{count} créneau",
    dayCountMany: "{count} créneaux",
    dayCountNone: "aucun créneau",
    dayEmpty: "Aucun créneau ce jour-là.",
    dayEmptyFilter: "Aucun créneau pour {name} ce jour-là.",
    practitionerFilter: "Filtrer par praticien",
    practitionerReset: "Voir tous les praticiens",
    cancelShort: "Annuler",
    viewOffers: "Voir les offres",
    panelClose: "Fermer",
    offerActive: "Offre en cours",
    offersPast: "Offres de ce créneau",
    offerTimeLeft: "temps restant",
    offerExpiring: "Offre expirée, mise à jour en cours…",
    offerRecipients: "Personnes prévenues",
    deliveriesTitle: "Suivi des envois",
    deliveriesLoading: "Chargement du suivi des envois…",
    deliveriesEmpty:
      "Aucune notification envoyée pour ce créneau pour l'instant.",
    deliveriesUnavailable:
      "Le suivi des envois n'est pas disponible pour ce créneau.",
    deliveriesFailed:
      "Impossible de charger le suivi des envois. Vérifiez votre connexion et réessayez.",
    deliveriesInvalid:
      "Le suivi des envois a reçu une réponse inattendue. Réessayez.",
    deliveriesPaused: "Suivi mis en pause",
    deliveriesShow: "Voir le détail",
    deliveriesHide: "Masquer le détail",
    deliveriesEmailNote:
      "La réception des courriels ne peut pas être confirmée : ils restent affichés comme envoyés.",
    deliveryDelivered: "Livré",
    deliverySent: "Envoyé",
    deliveryPending: "En attente",
    deliveryFailed: "Échec",
    deliveryCancelled: "Annulé",
    deliveryUnknown: "Statut inconnu",
    countDeliveredOne: "{count} livré",
    countDeliveredMany: "{count} livrés",
    countSentOne: "{count} envoyé",
    countSentMany: "{count} envoyés",
    countPendingOne: "{count} en attente",
    countPendingMany: "{count} en attente",
    countFailedOne: "{count} échec",
    countFailedMany: "{count} échecs",
    countCancelledOne: "{count} annulé",
    countCancelledMany: "{count} annulés",
    countUnknownOne: "{count} statut inconnu",
    countUnknownMany: "{count} statuts inconnus",
    deliveryFailedHint:
      "Envoi non confirmé. Contactez cette personne par un autre moyen.",
    deliveryJustNow: "à l'instant",
    badgeEmail: "Courriel",
    badgeSms: "SMS",
    badgeBoth: "SMS + Courriel",
    cancelTitle: "Annuler ce rendez\u2011vous\u00a0?",
    previewTitle: "Qui sera prévenu",
    previewLoading: "Recherche des personnes à prévenir…",
    previewFailed:
      "Impossible de savoir qui sera prévenu. Vous pouvez réessayer, ou annuler le rendez-vous sans cet aperçu.",
    previewBusy:
      "Service momentanément occupé. Seul l'aperçu est indisponible : vous pouvez réessayer, ou annuler le rendez-vous sans cet aperçu.",
    previewOne: "1 personne sera prévenue dès l'annulation.",
    previewMany: "{count} personnes seront prévenues dès l'annulation.",
    previewFirst: "La première qui accepte obtient la place.",
    previewWave:
      "Tout le monde est prévenu en même temps. Si ces offres expirent sans réponse, les relances suivantes se feront par vagues de {wave} au maximum.",
    previewNone:
      "Aucun client admissible n'est en attente pour ce créneau : personne ne sera prévenu.",
    cancelNotifyOne: "Annuler et prévenir 1 personne",
    cancelNotifyMany: "Annuler et prévenir {count} personnes",
    cancelOnly: "Annuler le rendez-vous",
    cancelAnyway: "Annuler le rendez-vous quand même",
    cancelKeep: "Garder le rendez-vous",
    contactTitle: "Coordonnées de l'établissement",
    contactText:
      "Elles apparaissent sur la page de confirmation du patient et dans l'invitation de calendrier (.ics).",
    contactAddress: "Adresse",
    contactPhone: "Téléphone de l'établissement",
    contactNone: "Non renseigné",
    contactSave: "Enregistrer",
    contactSaving: "Enregistrement…",
    contactSaved: "Les coordonnées sont enregistrées.",
    contactControl:
      "Retirez les tabulations, sauts de ligne et autres caractères invisibles.",
    contactUncertain:
      "Nous n'avons pas pu confirmer l'enregistrement. Vérifiez votre connexion et réessayez.",
    contactBusy:
      "Service momentanément occupé. Vérifiez les coordonnées enregistrées de l'établissement, puis réessayez dans quelques secondes.",
    contactForbidden:
      "Seul le propriétaire de l'établissement peut modifier ces coordonnées.",
  },
  nav: {
    label: "Pages de l'établissement",
    mobileLabel: "Navigation rapide",
    moreLabel: "Autres pages de l'établissement",
    daily: "Au quotidien",
    management: "Gestion",
    schedule: "Horaire",
    waitlist: "Liste d'attente",
    waitlistShort: "Attente",
    waitlistCount: "{count} en attente",
    services: "Services",
    qr: "Code QR",
    more: "Plus",
    close: "Fermer",
    team: "Équipe",
    calendar: "Calendrier",
    billing: "Facturation",
    audit: "Journal d'audit",
    role: "Rôle :",
    roleOwner: "Propriétaire",
    roleStaff: "Équipe",
    refreshFailed:
      "L'actualisation a échoué. Les informations affichées ne sont peut-être plus à jour.",
  },
  team: {
    title: "Équipe",
    loading: "Chargement de l'équipe…",
    loadFailed:
      "Impossible de charger l'équipe. Vérifiez votre connexion et réessayez.",
    ownerOnly:
      "Seul le propriétaire de l'établissement peut inviter ou retirer des membres de l'équipe.",
    membersTitle: "Membres actifs",
    you: "Vous",
    memberSince: "Membre depuis : {date}",
    remove: "Retirer",
    removeQuestion:
      "Retirer {email} de l'équipe ? Cette personne n'aura plus accès à l'établissement.",
    removeConfirm: "Confirmer le retrait",
    removing: "Retrait en cours…",
    removed: "Retrait de l'équipe effectué : {email}.",
    removeRefused: "Ce compte ne peut pas être retiré de l'équipe.",
    removeNotFound:
      "Ce compte ne fait plus partie de l'équipe. La liste est en cours d'actualisation.",
    removeUncertain:
      "Nous n'avons pas pu confirmer le retrait. Vérifiez votre connexion, puis la liste avant de réessayer.",
    inviteTitle: "Inviter un membre",
    inviteIntro:
      "Cette personne pourra gérer les créneaux, la liste d'attente, les services et le calendrier, mais pas la facturation ni l'équipe.",
    email: "Courriel",
    invite: "Créer l'invitation",
    inviting: "Création de l'invitation…",
    invited:
      "Invitation créée pour {email}. Copiez son lien dans les invitations en attente et envoyez-le à cette personne.",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    errorPending:
      "Une invitation est déjà en attente pour ce courriel. Copiez son lien dans la liste, ou révoquez-la pour en créer une autre.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Utilisez une autre adresse.",
    errorInvalid: "Ce courriel a été refusé. Vérifiez-le et réessayez.",
    inviteUncertain:
      "Nous n'avons pas pu confirmer l'invitation. Vérifiez votre connexion, puis la liste avant de réessayer.",
    invitationsTitle: "Invitations en attente",
    invitationsEmpty: "Aucune invitation en attente.",
    invitationPending: "En attente",
    invitationExpired: "Expirée",
    expiresAt: "Expiration : {date}",
    copyInvite: "Copier le lien d'invitation",
    inviteLink: "Lien d'invitation",
    revoke: "Révoquer",
    revokeQuestion:
      "Révoquer l'invitation de {email} ? Son lien ne fonctionnera plus.",
    revokeConfirm: "Confirmer la révocation",
    revoking: "Révocation en cours…",
    revoked: "Invitation révoquée : {email}.",
    revokeNotFound:
      "Cette invitation n'est plus en attente. La liste est en cours d'actualisation.",
    revokeUncertain:
      "Nous n'avons pas pu confirmer la révocation. Vérifiez votre connexion, puis la liste avant de réessayer.",
    errorForbidden: "Seul le propriétaire de l'établissement peut faire cette action.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  invite: {
    loading: "Chargement de votre invitation…",
    title: "Rejoignez l'équipe de {clinic}",
    intro: "Choisissez un mot de passe pour créer votre compte.",
    clinic: "Établissement",
    email: "Courriel",
    expires: "Invitation valable jusqu'au",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    confirmPassword: "Confirmer le mot de passe",
    submit: "Créer mon compte",
    submitting: "Création du compte…",
    opening: "Votre compte est créé. Ouverture du tableau de bord…",
    required: "Ce champ est requis.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    passwordMismatch: "Les deux mots de passe ne sont pas identiques.",
    login: "Se connecter",
    retry: "Réessayer",
    notFoundTitle: "Invitation introuvable",
    notFoundText:
      "Vérifiez que le lien est complet, ou demandez à l'établissement de vous l'envoyer de nouveau.",
    expiredTitle: "Cette invitation a expiré",
    expiredText:
      "Demandez au propriétaire de l'établissement de vous envoyer une nouvelle invitation.",
    revokedTitle: "Cette invitation a été révoquée",
    revokedText:
      "Ce lien ne permet plus de rejoindre l'équipe. Contactez le propriétaire de l'établissement si vous avez des questions.",
    usedTitle: "Cette invitation n'est plus disponible",
    usedText:
      "Elle a déjà été utilisée. Si vous avez créé votre compte, connectez-vous avec votre courriel et votre mot de passe.",
    errorTitle: "Une erreur est survenue",
    errorLoad:
      "Impossible d'afficher votre invitation. Vérifiez votre connexion et réessayez.",
    sessionTitle: "Votre compte est créé",
    sessionText:
      "Votre session n'a toutefois pas pu s'ouvrir. Vérifiez votre connexion et que votre navigateur accepte les témoins (cookies), puis réessayez ou connectez-vous.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous, ou demandez à l'établissement d'inviter une autre adresse.",
    errorInvalid:
      "Ce mot de passe a été refusé. Choisissez-en un autre d'au moins 8 caractères.",
    errorUncertain:
      "Nous n'avons pas pu confirmer la création de votre compte. Vérifiez votre connexion et réessayez : si le compte existe déjà, nous vous le dirons.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    errorBusy:
      "Service momentanément occupé, réessayez dans quelques secondes.",
  },
  calendar: {
    title: "Calendrier",
    loading: "Chargement du calendrier…",
    loadFailed:
      "Impossible de charger le calendrier. Vérifiez votre connexion et réessayez.",
    feedTitle: "S'abonner au calendrier",
    feedText:
      "Ajoutez ce lien à votre application de calendrier pour y voir les créneaux de l'établissement. Ils s'y mettent à jour automatiquement.",
    feedPrivate:
      "Ce lien est privé : toute personne qui l'a peut voir les créneaux de l'établissement.",
    feedUrl: "Lien privé du calendrier",
    timezone: "Fuseau horaire de l'établissement",
    setupTitle: "Comment l'ajouter",
    google: "Google Agenda",
    googleSteps:
      "Sur un ordinateur, ouvrez Google Agenda.\nÀ côté de « Autres agendas », cliquez sur +, puis sur « À partir de l'URL ».\nCollez le lien, puis cliquez sur « Ajouter un agenda ».",
    googleNote:
      "Google peut mettre plusieurs heures à afficher les changements.",
    apple: "Calendrier Apple",
    appleSteps:
      "Sur Mac, ouvrez Calendrier, puis Fichier > Nouvel abonnement à un calendrier.\nSur iPhone ou iPad, ouvrez Calendrier, touchez Calendriers, puis ajoutez un calendrier avec abonnement.\nCollez le lien et confirmez l'abonnement.",
    outlook: "Outlook",
    outlookSteps:
      "Ouvrez le calendrier d'Outlook sur le Web.\nChoisissez « Ajouter un calendrier », puis « S'abonner à partir du web ».\nCollez le lien, donnez un nom au calendrier, puis importez-le.",
    outlookNote:
      "Outlook peut mettre plusieurs heures à afficher les changements.",
    rotate: "Régénérer le lien",
    rotateQuestion:
      "Régénérer le lien ? Le lien actuel cessera aussitôt de fonctionner, et chaque calendrier abonné devra être ajouté de nouveau.",
    rotateConfirm: "Confirmer la régénération",
    rotating: "Régénération en cours…",
    rotated:
      "Le lien est régénéré. L'ancien ne fonctionne plus : utilisez celui affiché ci-dessus.",
    rotateOwnerOnly:
      "Seul le propriétaire de l'établissement peut régénérer ce lien privé.",
    rotateUncertain:
      "Nous n'avons pas pu confirmer la régénération. Vérifiez votre connexion, actualisez la page, puis copiez de nouveau le lien.",
    importTitle: "Importer un fichier .ics",
    importText:
      "Ajoutez comme créneaux réservés les rendez-vous à venir exportés d'un autre calendrier. Les doublons et les rendez-vous passés sont ignorés.",
    noServices:
      "Il faut au moins un service pour importer des rendez-vous. Créez-en un dans la section Services du tableau de bord.",
    noServicesLink: "Aller aux services",
    practitioner: "Praticien par défaut (facultatif)",
    practitionerHint:
      "Vous pouvez laisser ce champ vide si chaque événement a un titre.",
    source: "Rendez-vous à importer",
    chooseFile: "Choisir un fichier .ics",
    changeFile: "Choisir un autre fichier",
    fileHint: "256 Ko au maximum.",
    readingFile: "Lecture du fichier…",
    fileSelected: "Fichier choisi : {name}",
    clearFile: "Retirer le fichier",
    paste: "Ou collez le contenu du fichier .ics",
    required: "Ce champ est requis.",
    contentRequired:
      "Choisissez un fichier .ics ou collez son contenu ci-dessous.",
    contentTooLarge:
      "Ce contenu dépasse 256 Ko. Exportez une période plus courte et réessayez.",
    contentInvalid:
      "Ce contenu n'est pas un calendrier .ics. Il doit contenir BEGIN:VCALENDAR.",
    fileUnreadable: "Impossible de lire ce fichier. Choisissez-le de nouveau.",
    submit: "Importer les rendez-vous",
    submitting: "Importation en cours…",
    resultTitle: "Importation terminée",
    resultNone: "Aucun nouveau créneau n'a été ajouté.",
    resultSome: "Les nouveaux créneaux sont dans le tableau de bord.",
    imported: "Importés",
    skippedDuplicates: "Doublons ignorés",
    skippedPast: "Passés ignorés",
    viewSlots: "Voir les créneaux",
    errorInvalid:
      "L'importation a été refusée. Vérifiez que le contenu est un calendrier .ics valide de 256 Ko au maximum. Si des événements n'ont pas de titre, indiquez un praticien.",
    errorNotFound:
      "Ce service est introuvable. Choisissez-en un autre dans la liste actualisée.",
    errorUncertain:
      "Nous n'avons pas pu confirmer l'importation. Vérifiez votre connexion et réessayez : les créneaux déjà importés seront ignorés.",
    errorForbidden: "Vous n'avez pas accès au calendrier de cet établissement.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  billing: {
    title: "Facturation",
    loading: "Chargement de la facturation…",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    retry: "Réessayer",
    loadFailed:
      "Impossible de charger la facturation. Vérifiez votre connexion et réessayez.",
    refreshFailed:
      "L'actualisation a échoué. Les informations affichées ne sont peut-être plus à jour.",
    checkoutSuccess:
      "Merci ! Votre abonnement sera à jour d'ici quelques instants. Si le statut ci-dessous n'a pas changé, actualisez la page.",
    checkoutCancel:
      "Le paiement n'a pas été complété. Vous pouvez choisir un forfait quand vous le voulez.",
    notConfigured:
      "Stripe n'est pas encore configuré dans cet environnement : le paiement en ligne est indisponible pour le moment. Vos données et votre tableau de bord restent accessibles.",
    ownerOnly:
      "Seul le propriétaire de l'établissement peut gérer l'abonnement et la facturation. Vous consultez cette page en lecture seule.",
    statusTitle: "Votre abonnement",
    adminAccountTitle: "Compte administrateur — aucun abonnement requis",
    adminAccountText: "Toutes les fonctionnalités restent actives, sans essai ni facturation.",
    errorAdminAccount: "Ce compte administrateur n'a pas besoin d'abonnement.",
    statusTrialing: "Essai gratuit",
    statusTrialOver: "Essai terminé",
    statusActive: "Actif",
    statusPastDue: "Paiement en retard",
    statusCanceled: "Annulé",
    trialDaysOne: "Il reste {count} jour à votre essai gratuit.",
    trialDaysMany: "Il reste {count} jours à votre essai gratuit.",
    trialOverText:
      "Il reste 0 jour à votre essai gratuit. Choisissez un forfait pour continuer à offrir vos annulations à la liste d'attente.",
    activeText: "Votre abonnement est en règle.",
    pastDueText:
      "Votre dernier paiement a échoué. Mettez à jour votre mode de paiement pour continuer à offrir vos annulations à la liste d'attente.",
    canceledText:
      "Votre abonnement est annulé. Choisissez un forfait pour vous réabonner.",
    currentPlan: "Forfait",
    trialEnd: "Fin de l'essai",
    periodEnd: "Fin de la période en cours",
    planTrial: "Essai",
    planSolo: "Solo",
    planClinic: "Clinique",
    manage: "Gérer mon abonnement",
    roiTitle: "Ce que CréneauLibre vous rapporte",
    filledSlots: "Créneaux comblés ce mois-ci",
    savedRevenue: "Revenus sauvés ce mois-ci",
    activeWaitlist: "Clients en liste d'attente",
    plansTitle: "Forfaits",
    priceSolo: "29 $ CA / mois",
    priceClinic: "49 $ CA / mois",
    current: "Forfait actuel",
    subscribe: "S'abonner",
    managePlan: "Gérer dans le portail",
    upgrade: "Passer à ce forfait",
    downgrade: "Passer à ce forfait",
    redirecting: "Ouverture de Stripe…",
    errorForbidden: "Vous n'avez pas accès à la facturation de cet établissement.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorNoCustomer:
      "Aucun compte de facturation n'existe encore pour cet établissement. Choisissez d'abord un forfait.",
    errorAlreadySubscribed:
      "Un abonnement est déjà en cours pour cet établissement. Utilisez « Gérer mon abonnement » pour changer de forfait ou mettre à jour votre paiement dans le portail de facturation.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  audit: {
    title: "Journal d'audit",
    intro:
      "Retrouvez qui a fait quoi dans votre établissement. Les heures sont celles de Toronto.",
    loading: "Chargement du journal d'audit…",
    loadFailed:
      "Impossible de charger le journal d'audit. Vérifiez votre connexion et réessayez.",
    restrictedTitle: "Accès réservé au propriétaire",
    restrictedText:
      "Le journal d'audit est réservé au propriétaire de l'établissement. Si vous avez besoin d'un renseignement, adressez-vous à cette personne.",
    backToDashboard: "Retour au tableau de bord",
    filtersTitle: "Filtres",
    filterAction: "Action",
    allActions: "Toutes les actions",
    filterEntity: "Type d'élément",
    allEntities: "Tous les types",
    from: "Du",
    to: "Au",
    rangeInvalid: "Choisissez une date égale ou postérieure à la date de début.",
    resetFilters: "Réinitialiser les filtres",
    eventsTitle: "Événements",
    empty:
      "Aucun événement pour l'instant. Les prochaines actions de votre équipe apparaîtront ici.",
    emptyFiltered: "Aucun événement ne correspond à ces filtres.",
    columnDate: "Date et heure",
    columnActor: "Auteur",
    columnAction: "Action",
    columnEntity: "Élément",
    columnDetails: "Détails",
    system: "Système",
    /** Shown instead of an account when the patient or the carrier acted. */
    patientStop: "Patient (STOP)",
    patientStart: "Patient (START)",
    carrier: "Opérateur (21610)",
    patientLink: "Patient (lien de désinscription)",
    pagination: "Pagination du journal d'audit",
    totalOne: "{count} événement",
    totalMany: "{count} événements",
    pageOf: "Page {page} / {total}",
    previous: "Précédent",
    next: "Suivant",
    actions: {
      SLOT_CREATED: "Créneau créé",
      SLOT_UPDATED: "Créneau modifié",
      SLOT_DELETED: "Créneau supprimé",
      SLOT_CANCELLED: "Créneau annulé",
      STAFF_INVITED: "Membre invité",
      STAFF_INVITATION_REVOKED: "Invitation révoquée",
      STAFF_INVITATION_ACCEPTED: "Invitation acceptée",
      STAFF_REMOVED: "Membre retiré",
      SERVICE_CREATED: "Service créé",
      SERVICE_UPDATED: "Service modifié",
      SERVICE_PRICE_CHANGED: "Prix modifié",
      SERVICE_DELETED: "Service supprimé",
      WAITLIST_ENTRY_DELETED: "Inscription supprimée",
      WAITLIST_CONSENT_RECORDED: "Consentement enregistré à l'ajout",
      WAITLIST_CONSENT_ATTESTED: "Consentement confirmé par l'établissement",
      WAITLIST_SMS_OPTED_OUT: "Désinscription des SMS (STOP)",
      WAITLIST_SMS_OPTED_IN: "Désinscription des SMS annulée (START)",
      WAITLIST_SMS_CARRIER_OPT_OUT_21610: "SMS bloqués par l'opérateur (21610)",
      WAITLIST_EMAIL_UNSUBSCRIBED: "Désinscription des courriels",
      CLINIC_CONTACT_UPDATED: "Coordonnées de l'établissement modifiées",
    },
    entities: {
      SLOT: "Créneau",
      SERVICE: "Service",
      STAFF_INVITATION: "Invitation",
      USER: "Compte utilisateur",
      WAITLIST_ENTRY: "Inscription à la liste d'attente",
      CLINIC: "Établissement",
    },
    statuses: {
      BOOKED: "Réservé",
      OPEN: "Libre",
      CLAIMED: "Repris",
      EXPIRED: "Expiré",
      WAITING: "En attente",
      NOTIFIED: "Prévenu",
      CANCELLED: "Annulé",
      PENDING: "En attente",
      ACCEPTED: "Acceptée",
      REVOKED: "Révoquée",
    },
    /** Statuses that read differently for a waitlist entry. */
    waitlistStatuses: {
      CLAIMED: "Créneau obtenu",
    },
    sources: {
      ICS_IMPORT: "Import .ics",
      TWILIO_WEBHOOK: "Réponse par SMS",
      TWILIO_21610: "Envoi refusé par Twilio (erreur 21610)",
      PUBLIC_UNSUBSCRIBE: "Lien de désinscription",
    },
    channel: "Canal\u00a0: {channel}",
    priceChange: "{service}\u00a0: {change}",
    minutes: "{count} min",
    offersOne: "{count} offre envoyée",
    offersMany: "{count} offres envoyées",
    serviceNumber: "Service n°\u00a0{id}",
  },
  adminStats: {
    title: "Statistiques",
    /** Shown before the access is known: must not tell what the page is. */
    loading: "Chargement…",
    loadFailed:
      "Impossible de charger cette page. Vérifiez votre connexion et réessayez.",
    refreshFailed:
      "L'actualisation a échoué. Les chiffres affichés ne sont peut-être plus à jour.",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    retry: "Réessayer",
    generatedAt: "Données générées le {date}",
    totalsTitle: "Totaux",
    realClinics: "Établissements réels",
    internalClinics: "Établissements internes / tests",
    activeDemos: "Démos actives",
    demoTitle: "Sessions de démo",
    last7Days: "7 derniers jours",
    last30Days: "30 derniers jours",
    chartTitle: "Sessions par jour",
    chartLabel:
      "Diagramme des sessions de démo par jour, du {start} au {end} (maximum\u00a0: {max} par jour)",
    dailyValues: "Voir les valeurs par jour",
    scrollableTable: "Tableau à faire défiler\u00a0: {title}",
    noRealClinics: "Aucun établissement réel pour l'instant",
    noInternalClinics: "Aucun établissement interne ou de test.",
    columnName: "Nom",
    columnCreatedAt: "Inscription",
    columnPlan: "Forfait / statut",
    columnUsers: "Utilisateurs",
    columnServices: "Services",
    columnSlots: "Créneaux",
    columnWaitlist: "Liste d'attente",
    columnOffersSent: "Offres envoyées",
    columnOffersClaimed: "Offres réclamées",
    columnLastActivity: "Dernière activité",
  },
};

export type Dictionary = typeof fr;

const en: Dictionary = {
  titles: {
    home: "Your cancelled appointments fill themselves",
    login: "Business sign-in",
    claim: "Claim a slot",
    waitlist: "Waitlist",
    unsubscribe: "Unsubscribe",
    invite: "Join a team",
    privacy: "Privacy Policy",
    terms: "Terms of Service",
    notFound: "Page not found",
  },
  notFound: {
    title: "This page could not be found",
    text: "The address may be incomplete, or the page no longer exists.",
    home: "Go to the home page",
    patient:
      "Did you come from a text or an email from your business? Open the full link again from the message.",
  },
  pageError: {
    title: "Something went wrong",
    text: "This page could not be displayed. Try again. If the problem continues, come back a little later.",
    retry: "Try again",
  },
  theme: {
    label: "Appearance",
    system: "Auto",
    light: "Light",
    dark: "Dark",
  },
  header: {
    home: "CréneauLibre, home",
    login: "Business sign-in",
    trial: "Free trial",
    skip: "Skip to content",
    dashboard: "Dashboard",
    language: "Language",
  },
  footer: {
    label: "Footer",
    tagline:
      "Waitlist management and cancelled-slot alerts for clinics and salons.",
    links: "Legal information and contact",
    privacy: "Privacy Policy",
    terms: "Terms of Service",
    copyright: "© 2026 CréneauLibre",
  },
  home: {
    title: "Cancelled appointments that fill themselves.",
    intro:
      "CréneauLibre offers every cancellation to your waitlist right away, by text or email. The first person to respond gets the spot.",
    audience:
      "For dental, physiotherapy, osteopathy and chiropractic clinics, and for salons.",
    register: "Create my account",
    openDashboard: "Open my dashboard",
    assurance1: "14 days free, no credit card",
    assurance2: "Nothing to install, for you or your clients",
    assurance3: "In French and English",
    demoHint: "A fictional clinic, already filled in. No sign-up required.",
    previewTitle: "Example of a day",
    previewDay: "Tuesday",
    previewBooked: "Booked",
    previewCancelled: "Cancelled at {time}",
    previewFilled: "Filled",
    previewFilledBy: "Taken by {name} at {time}",
    previewServiceA: "Annual exam",
    previewServiceB: "Dental cleaning",
    previewServiceC: "Cavity treatment",
    previewServiceD: "Orthodontic follow-up",
    previewSaved: "Revenue saved",
    clinicsTitle: "Fewer calls for your team",
    clinicsText:
      "No more reaching people one by one. You cancel the appointment in CréneauLibre, and the waitlist is notified.",
    patientsTitle: "An earlier spot for your clients",
    patientsText:
      "One click from the text or email is enough, with no account to create. First come, first served, and never a double booking.",
    howTitle: "How it works",
    step1Title: "An appointment is cancelled",
    step1Text: "You release the slot in two clicks in CréneauLibre.",
    step2Title: "The waitlist is notified",
    step2Text:
      "People waiting for that service receive a personal link by text or email.",
    step3Title: "The first to respond gets it",
    step3Text:
      "The slot is theirs. Everyone else sees right away that it is no longer available.",
    startTitle: "What you need to get started",
    startIntro:
      "A business name, an email and a password. The rest happens in the dashboard, which guides you.",
    start1Title: "List your services",
    start1Text: "A name, a duration and, if you like, a price.",
    start2Title: "Put up your QR code",
    start2Text:
      "The poster is ready to print. Your clients sign themselves up with their phone.",
    start3Title: "Add your appointments",
    start3Text:
      "Enter them one by one, or import the .ics file of your calendar.",
    faqTitle: "Frequently asked questions",
    faq: [
      {
        question: "Do my clients need to create an account?",
        answer:
          "No. They sign up with their name and an email or mobile number, then accept a spot from the link they receive. No app, no password.",
      },
      {
        question: "What if two people respond at the same time?",
        answer:
          "Only one gets the spot. The other sees right away that it is taken, and keeps their place on the waitlist.",
      },
      {
        question: "Do I have to change my booking software?",
        answer:
          "No. You can import your appointments with an .ics file and see your slots in Google Calendar, Apple Calendar or Outlook. Good to know: it is the cancellation made in CréneauLibre that notifies the waitlist.",
      },
      {
        question: "What happens after the 14-day trial?",
        answer:
          "You choose a plan to keep offering your cancellations. Nothing is charged without your consent, since the trial does not ask for a card. You can cancel a subscription at any time.",
      },
      {
        question: "How is my clients' information handled?",
        answer:
          "It is only used to manage your waitlist and send the alerts. People who sign up online give their consent, and we do not sell any information.",
      },
    ],
    faqPrivacy: "Read the privacy policy",
    closingTitle: "Ready for your next cancellation?",
    closingText: "Create your account now and put up your QR code today.",
    closingContact: "A question before you start? Write to us:",
    pricingTitle: "Pricing",
    pricingIntro:
      "Start with a 14-day free trial, no credit card needed. You choose a plan afterwards.",
    trialBadge: "14 days free",
    planSoloFor: "For professionals who work on their own.",
    planSolo1: "Cancellations offered automatically by text and email",
    planSolo2: "Public sign-up page with a QR code",
    planSolo3: "Saved revenue tracked every month",
    planClinicFor: "For clinics and salons with a team.",
    planClinic1: "Schedules of several practitioners in one place",
    planClinic2: "Access for your team, without billing",
    planClinic3: "Calendar shared with Google, Apple or Outlook",
    planCta: "Start the free trial",
  },
  demo: {
    cta: "Try the 1-click demo",
    loginCta: "Try the demo without an account",
    starting: "Preparing the demo…",
    errorRateLimited:
      "Too many demos were started from your connection. Wait a minute, then try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorSession:
      "The demo is ready, but your session could not be opened. Check that your browser accepts cookies, then try again.",
    errorGeneric: "The demo could not be started. Try again in a moment.",
  },
  auth: {
    title: "Business sign-in",
    intro: "Manage your cancellations and your waitlist in one place.",
    trialNote: "14-day free trial, no credit card needed.",
    or: "or",
    loading: "Loading…",
    modes: "Sign in or sign up",
    loginTab: "Sign in",
    registerTab: "Sign up",
    clinicName: "Your business name",
    email: "Email",
    password: "Password",
    passwordHint: "At least 8 characters.",
    showPassword: "Show",
    hidePassword: "Hide",
    loginSubmit: "Sign in",
    loginLoading: "Signing in…",
    registerSubmit: "Create account",
    registerLoading: "Creating account…",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@example.ca.",
    passwordShort: "The password must be at least 8 characters long.",
    errorCredentials: "Incorrect email or password.",
    errorEmailTaken:
      "An account already exists with this email. Sign in instead.",
    errorClinicTaken:
      "A business is already registered under this name. Choose another name, for example by adding your neighbourhood or city.",
    errorConflict:
      "This information is already used by another account. Change your business name or the email, or sign in.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    redirecting: "Opening the dashboard…",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
    errorSessionOpen:
      "Your credentials were accepted, but your session could not be opened. Check your connection and that your browser accepts cookies, then sign in again.",
    sessionUnavailable:
      "We could not check your session. Check your connection and try again.",
    retry: "Try again",
  },
  claim: {
    loading: "Loading your offer…",
    title: "A slot has opened up for you",
    until: "Until {time}",
    practitioner: "With {name}",
    firstCome: "The first yes gets it",
    expires: "Offer valid until",
    countdownLabel: "Time left to respond",
    submit: "Claim this slot",
    submitting: "Booking…",
    ignore:
      "Not available? Ignore this offer — you keep your spot on the waitlist.",
    confirmedTitle: "You’re confirmed",
    addToCalendar: "Add to my calendar (.ics)",
    openGoogleCalendar: "Open in Google Calendar",
    newTab: "new tab",
    calendarTitle: "{service} – {clinic}",
    calendarDetails: "Practitioner: {practitioner}\nBusiness: {clinic}",
    takenTitle: "Someone else answered first",
    takenText: "This slot has already been taken.",
    expiredTitle: "This offer has expired",
    expiredText: "The time to respond has run out.",
    stillWaitingTitle: "Your spot on the waitlist",
    stillWaitingText:
      "If your waitlist registration is still active, you keep your place on the waitlist and we’ll message you as soon as another slot opens.",
    nothingToDo: "There is nothing you need to do. You can close this page.",
    ineligibleTitle: "This offer is no longer available to you",
    ineligibleText:
      "Your waitlist registration was cancelled or has already been used to get a slot. This link can no longer be used to claim this slot.",
    ineligibleContact: "Contact the business if you have any questions.",
    ineligibleContactNamed: "Contact {clinic} if you have any questions.",
    notFoundTitle: "Offer not found",
    notFoundText:
      "Check that the link from the text or email is complete, then open it again.",
    errorTitle: "Something went wrong",
    errorLoadText:
      "We could not display your offer. Check your connection and try again.",
    errorClaimText:
      "We could not confirm the booking. Check your connection and try again.",
    unconfirmed:
      "Your previous attempt could not be confirmed. The slot is still being offered, so you can try again.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
    retry: "Try again",
  },
  publicWaitlist: {
    loading: "Loading the waitlist…",
    title: "Waitlist",
    intro:
      "If an appointment is cancelled, you get a quick alert with a link to take the spot. No account to create.",
    clinic: "Business",
    service: "Service",
    servicePlaceholder: "Choose a service",
    serviceOption: "{name} ({minutes} min)",
    patientName: "Full name",
    channel: "Notify me by",
    channelEmail: "Email",
    channelSms: "Text message",
    channelBoth: "Email and text message",
    email: "Email",
    phone: "Phone",
    consentSms:
      "I agree to receive alerts from {clinic} by text message (SMS) when a slot opens up. I can unsubscribe at any time by replying STOP.",
    consentEmail:
      "I agree to receive alerts from {clinic} by email when a slot opens up. Each email contains an unsubscribe link.",
    consentPrivacy: "See our",
    consentPrivacyLink: "privacy policy",
    newTab: "new tab",
    submit: "Join the waitlist",
    submitting: "Joining…",
    required: "This field is required.",
    serviceRequired: "Choose a service.",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89. In Canada and the US, the area code and the next three digits cannot start with 0 or 1.",
    emailRejected:
      "This email was not accepted. Check it, for example name@example.com.",
    phoneRejected:
      "This phone number was not accepted. Check it, for example 514-555-0199.",
    consentRequired: "Check this box so the business can notify you.",
    consentRequiredNamed: "Check this box so {clinic} can notify you.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNotFound:
      "This business or service could not be found. Reload the page to see the services it offers.",
    errorNotFoundNamed: "Could not find {clinic} or this service. Reload the page to see the services it offers.",
    errorUncertain:
      "We could not confirm that you joined. Check your connection and try again: if you are already on the list, we will let you know.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
    reloadClinic: "Reload the page",
    joinedTitle: "You are on the waitlist",
    joinedTextEmail:
      "If a slot opens up, you will receive an email with a link to claim it.",
    joinedTextSms:
      "If a slot opens up, you will receive a text message with a link to claim it.",
    joinedTextBoth:
      "If a slot opens up, you will receive a text message and an email with a link to claim it.",
    joinedNext:
      "First come, first served: open the link as soon as you get it. Until then, there is nothing you need to do.",
    alreadyTitle: "You are already on the waitlist for this service",
    alreadyText:
      "Everything is in order: your registration is on file. You will be notified if a slot opens up.",
    alreadyTextNamed: "Everything is in order: your registration is on file. {clinic} will notify you if a slot opens up.",
    closedTitle: "The waitlist is not open yet",
    closedText:
      "{clinic} has no services available online right now. Check back later or contact {clinic}.",
    closedTextFallback: "The business has no services available online right now. Check back later or contact the business.",
    notFoundTitle: "Business not found",
    notFoundText:
      "Check that the link is complete, or ask your business to send it to you again.",
    loadErrorTitle: "Something went wrong",
    loadErrorText:
      "We could not display the waitlist. Check your connection and try again.",
    retry: "Try again",
  },
  unsubscribe: {
    loading: "Loading your unsubscribe request…",
    title: "Unsubscribe from emails from {clinic}?",
    text: "You will no longer receive emails from {clinic} about freed-up slots.",
    clinicFallback: "your business",
    submit: "Confirm unsubscription",
    submitting: "Unsubscribing…",
    doneTitle: "You are unsubscribed from emails from {clinic}.",
    doneText: "There is nothing else you need to do. You can close this page.",
    /** Approved text: do not change without a green light. */
    recorded: "Your request has been recorded. You will no longer receive emails from this business.",
    /** Same approved wording with the business name; requires a green light. */
    recordedNamed: "Your request has been recorded. You will no longer receive emails from {clinic}.",
    notFoundTitle: "Invalid link",
    notFoundText: "This unsubscribe link is not valid or has expired.",
    errorTitle: "Something went wrong",
    errorLoadText:
      "We could not display this page. Check your connection and try again.",
    errorSubmitText:
      "We could not confirm that you are unsubscribed. Check your connection and try again.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
    retry: "Try again",
  },
  dashboard: {
    loading: "Loading the dashboard…",
    signedInAs: "Account:",
    logout: "Sign out",
    loggingOut: "Signing out…",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    listRefreshing: "Refreshing the list…",
    refreshFailed: "Refresh failed. The lists shown may be out of date.",
    loadFailed:
      "Could not load the dashboard. Check your connection and try again.",
    retry: "Try again",
    waitlistPeople: "People on the list",
    servicesOffered: "Services offered",
    service: "Service",
    servicePlaceholder: "Choose a service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Add a service in the Services section first.",
    optional: "optional",
    required: "This field is required.",
    errorSession: "Your session has expired. Sign in again.",
    errorForbidden: "You don't have access to this business's data.",
    errorSubscription:
      "This action requires an active subscription. See the Billing page.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
    errorBusyUncertain:
      "The service is busy right now. Check the list to avoid a duplicate, then try again in a few seconds.",
    editBusy:
      "The service is busy right now. Check the list, then try again in a few seconds.",
    subscriptionPastDue:
      "Your last payment failed. Update your payment to keep offering cancellations to your waitlist.",
    subscriptionCanceled:
      "Your subscription is canceled. Subscribe again to keep offering cancellations to your waitlist.",
    subscriptionTrialOver:
      "Your free trial has ended. Choose a plan to keep offering cancellations to your waitlist.",
    subscriptionRequired:
      "An active subscription is required to offer cancellations to your waitlist.",
    subscriptionLink: "Go to billing",
    errorUncertain:
      "We could not confirm that this was added. Check your connection, then check the list before trying again, to avoid a duplicate.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorConflict:
      "This conflicts with existing data. Check the list and try again.",
    errorIneligible:
      "This patient cannot be added to the waitlist for this service.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    filterAll: "All",
    slotBooked: "Booked",
    slotClaimed: "Claimed",
    slotExpired: "Expired",
    slotsEmpty: "No slots yet.",
    slotsEmptyHint:
      "Add your upcoming appointments. If one of them is cancelled, the waitlist is notified right away.",
    startTitle: "Getting started",
    startIntro: "Three steps, in any order.",
    startDone: "Done",
    startTodo: "To do",
    startServices: "List your services and their price",
    startServicesText:
      "A first service is already there: edit it and add your own. The price is used to work out your saved revenue.",
    startServicesLink: "See my services",
    startQr: "Invite your clients to sign up",
    startQrText:
      "Print the poster with your QR code, or send the link to your page.",
    startQrLink: "See my QR code",
    startSlots: "Add your appointments",
    startSlotsText:
      "Use “Add slot” below, or import the .ics file of your calendar.",
    startSlotsLink: "Import a calendar",
    cascadeNote:
      "If the first clients don't reply before the offer expires, the next wave on the waitlist is notified automatically.",
    addingSlot: "Adding slot…",
    slotAdded: "The slot has been added.",
    practitioner: "Practitioner",
    startsAt: "Start",
    endsAt: "End",
    timeZoneHint:
      "Toronto time (Eastern Time), whatever time zone your device uses.",
    timeInvalid: "Enter a valid date and time.",
    timeNonexistent:
      "This time does not exist in Toronto: clocks go forward one hour that day. Choose another time.",
    timeAmbiguous:
      "This time occurs twice in Toronto: clocks go back one hour that day. Choose another time.",
    endBeforeStart: "The end must be after the start.",
    back: "Go back",
    cancelling: "Cancelling…",
    cancelDone: "Appointment cancelled: {details}.",
    offersNone: "No offers sent: nobody is waiting for this service.",
    offersOne: "{count} offer sent to the waitlist.",
    offersMany: "{count} offers sent to the waitlist.",
    cancelConflict:
      "This appointment can no longer be cancelled. Check its status in the list.",
    cancelUncertain:
      "We could not confirm the cancellation. Check your connection, then check the slot's status before trying again.",
    cancelBusy:
      "The service is busy right now. Check the slot's status, then try again in a few seconds.",
    offersLoading: "Loading offers…",
    offersEmpty: "No offers for this slot",
    offersFailed:
      "Could not load the offers. Check your connection and try again.",
    offersNotFound: "This slot could not be found. Refresh the dashboard.",
    offerPending: "Pending",
    offerClaimed: "Got the slot",
    offerExpired: "Expired",
    offerSuperseded: "Slot already taken",
    removedPerson: "Removed person",
    offerSentAt: "Sent: {date}",
    copyLink: "Copy link",
    copied: "Copied!",
    copyFailed:
      "Automatic copying did not work. Select the link below and copy it.",
    offerLink: "Claim link",
    openLink: "Open link",
    newTab: "new tab",
    publicLinkTitle: "Your sign-up page",
    publicLinkHeading: "Your clients sign themselves up",
    publicLinkText:
      "Display this QR code at the counter or share the link: your clients join the waitlist without calling you.",
    qrAlt: "QR code leading to the {clinic} waitlist",
    qrUnavailable: "Your business's QR code is not available right now.",
    qrLoading: "Creating the QR code…",
    qrFailed:
      "The QR code could not be created. The link below still works.",
    downloadSvg: "Download SVG",
    downloadPng: "Download PNG",
    downloadFailed:
      "The download did not work. Try again, or choose the other format.",
    printPoster: "Print the counter poster",
    posterTitle: "Looking for an earlier appointment?",
    posterText:
      "Scan this code to get a text or email alert as soon as a spot opens up.",
    posterUrl: "Or go to this address:",
    kpiTitle: "Your results",
    kpiLoading: "Loading results…",
    kpiUnavailable: "Results are unavailable right now.",
    kpiRevenueHint: "Based on the price of your services.",
    waitlistEmpty: "Nobody is waiting right now.",
    waitlistEmptyHint:
      "Share your sign-up page or your QR code: your clients add themselves.",
    waitlistFinished: "Finished registrations ({count})",
    waitlistWaiting: "Waiting",
    waitlistNotified: "Notified",
    waitlistClaimed: "Got a slot",
    waitlistCancelled: "Cancelled",
    removeEntry: "Remove from waitlist",
    removeQuestion:
      "Remove {name} from the waitlist? Their pending offers will no longer be valid.",
    removeConfirm: "Confirm removal",
    removing: "Removing…",
    removeDone: "Removed from the waitlist: {name}.",
    removeNotFound:
      "This waitlist entry could not be found. The list is being refreshed.",
    removeConflict:
      "This patient already got a slot or was already removed. Check their status in the list.",
    removeUncertain:
      "We could not confirm the removal. Check your connection, then check the patient's status before trying again.",
    patientBusy:
      "The service is busy right now. Check the patient's status, then try again in a few seconds.",
    addEntry: "Add a patient",
    addingEntry: "Adding patient…",
    entryAdded: "The patient has been added to the waitlist.",
    attestSms:
      "I confirm that this patient agreed to receive messages from {clinic} by text message (SMS) about freed-up slots.",
    attestEmail:
      "I confirm that this patient agreed to receive messages from {clinic} by email about freed-up slots.",
    attestRequired:
      "Check this box to confirm the patient's consent for this channel.",
    errorConsentRequired:
      "The patient's consent must be confirmed for each contact method entered.",
    consentList: "Consent by channel",
    consentStatus: "{channel}: {status}",
    consentOkSms: "SMS allowed",
    consentOkEmail: "Email allowed",
    consentMissing: "Consent missing",
    consentOptedOutSms: "Unsubscribed (STOP)",
    consentOptedOutEmail: "Unsubscribed",
    smsOptOutScope: "Applies to all CréneauLibre businesses",
    consentUnavailableSms: "SMS unavailable",
    consentUnavailableEmail: "Email unavailable",
    consentUnknown: "Status unknown",
    attestAction: "Confirm consent",
    attesting: "Confirming…",
    attestDone: "Consent confirmed ({channel}): {name}.",
    attestConflict:
      "This consent cannot be confirmed right now. Check the patient's status in the list before trying again.",
    attestOptedOut:
      "This patient unsubscribed from this channel: the business cannot reactivate it.",
    attestNoContact: "This patient has no contact details for this channel.",
    attestUnavailable: "SMS isn't available for this number.",
    attestInactive: "This registration is no longer active.",
    attestInvalidPhone:
      "The phone number on file for this patient is invalid. To correct it, remove this registration, then add the patient again.",
    attestInvalidEmail:
      "The email on file for this patient is invalid. To correct it, remove this registration, then add the patient again.",
    attestUncertain:
      "We could not check that the consent was saved. Check your connection, then check the patient's status before trying again.",
    patientName: "Patient name",
    channel: "Notify by",
    channelSummary: "Notify by: {channel}",
    channelEmail: "Email",
    channelSms: "Text message",
    channelBoth: "Email and text message",
    email: "Email",
    phone: "Phone",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89. In Canada and the US, the area code and the next three digits cannot start with 0 or 1.",
    emailRejected:
      "This email was not accepted. Check it, for example name@example.com.",
    phoneRejected:
      "This phone number was not accepted. Check it, for example 514-555-0199.",
    servicesEmpty: "No services yet.",
    addService: "Add a service",
    addingService: "Adding service…",
    serviceAdded: "The service has been added.",
    serviceEdit: "Edit",
    serviceSave: "Save",
    serviceSaving: "Saving…",
    serviceSaved: "The service has been updated.",
    serviceKeep: "Close without changes",
    serviceName: "Service name",
    duration: "Duration in minutes",
    durationInvalid: "Enter a whole number of minutes greater than 0.",
    minutes: "{count} min",
    price: "Price ($ CAD)",
    priceHint: "Used to calculate your saved revenue. Example: 85 or 85.50.",
    priceInvalid: "Enter a price of $0 or more, for example 85 or 85.50.",
    priceTooHigh: "Enter a price of $100,000 or less.",
    priceNone: "No price set",
    slotOpen: "Offering",
    addSlot: "Add slot",
    newSlotTitle: "New slot",
    addSlotSubmit: "Save slot",
    endComputed: "Based on the length of the service ({count} min). You can change it.",
    practitionerPicks: "Practitioners at the business",
    weekPicker: "Choose a day",
    weekPrevious: "Previous week",
    weekNext: "Next week",
    today: "Today",
    dayOffering: "offering",
    dayBadgeOne: "{count} appt",
    dayBadgeMany: "{count} appts",
    dayCountOne: "{count} slot",
    dayCountMany: "{count} slots",
    dayCountNone: "no slots",
    dayEmpty: "No slots on this day.",
    dayEmptyFilter: "No slots for {name} on this day.",
    practitionerFilter: "Filter by practitioner",
    practitionerReset: "Show all practitioners",
    cancelShort: "Cancel",
    viewOffers: "View offers",
    panelClose: "Close",
    offerActive: "Active offer",
    offersPast: "Offers for this slot",
    offerTimeLeft: "time left",
    offerExpiring: "Offer expired, updating…",
    offerRecipients: "People notified",
    deliveriesTitle: "Delivery tracking",
    deliveriesLoading: "Loading delivery tracking…",
    deliveriesEmpty: "No notification sent for this slot yet.",
    deliveriesUnavailable: "Delivery tracking is not available for this slot.",
    deliveriesFailed:
      "Could not load delivery tracking. Check your connection and try again.",
    deliveriesInvalid:
      "Delivery tracking received an unexpected response. Try again.",
    deliveriesPaused: "Tracking paused",
    deliveriesShow: "Show details",
    deliveriesHide: "Hide details",
    deliveriesEmailNote:
      "Email delivery cannot be confirmed: emails stay shown as sent.",
    deliveryDelivered: "Delivered",
    deliverySent: "Sent",
    deliveryPending: "Pending",
    deliveryFailed: "Failed",
    deliveryCancelled: "Cancelled",
    deliveryUnknown: "Unknown status",
    countDeliveredOne: "{count} delivered",
    countDeliveredMany: "{count} delivered",
    countSentOne: "{count} sent",
    countSentMany: "{count} sent",
    countPendingOne: "{count} pending",
    countPendingMany: "{count} pending",
    countFailedOne: "{count} failed",
    countFailedMany: "{count} failed",
    countCancelledOne: "{count} cancelled",
    countCancelledMany: "{count} cancelled",
    countUnknownOne: "{count} unknown status",
    countUnknownMany: "{count} unknown statuses",
    deliveryFailedHint:
      "Delivery not confirmed. Contact this person another way.",
    deliveryJustNow: "just now",
    badgeEmail: "Email",
    badgeSms: "SMS",
    badgeBoth: "SMS + Email",
    cancelTitle: "Cancel this appointment?",
    previewTitle: "Who will be notified",
    previewLoading: "Looking for people to notify…",
    previewFailed:
      "Could not find out who will be notified. You can try again, or cancel the slot without this preview.",
    previewBusy:
      "The service is busy right now. Only the preview is unavailable: you can try again, or cancel the slot without this preview.",
    previewOne: "1 person will be notified as soon as you cancel.",
    previewMany: "{count} people will be notified as soon as you cancel.",
    previewFirst: "The first to accept gets the spot.",
    previewWave:
      "Everyone is notified at the same time. If these offers expire without a reply, later offers go out in waves of up to {wave}.",
    previewNone:
      "No eligible client is waiting for this slot: nobody will be notified.",
    cancelNotifyOne: "Cancel and notify 1 person",
    cancelNotifyMany: "Cancel and notify {count} people",
    cancelOnly: "Cancel appointment",
    cancelAnyway: "Cancel slot anyway",
    cancelKeep: "Keep the appointment",
    contactTitle: "Business contact details",
    contactText:
      "They appear on the patient's confirmation screen and in the calendar invite (.ics).",
    contactAddress: "Address",
    contactPhone: "Business phone",
    contactNone: "Not set",
    contactSave: "Save",
    contactSaving: "Saving…",
    contactSaved: "The contact details have been saved.",
    contactControl:
      "Remove any tabs, line breaks and other invisible characters.",
    contactUncertain:
      "We could not confirm that this was saved. Check your connection and try again.",
    contactBusy:
      "The service is busy right now. Check the business's saved contact details, then try again in a few seconds.",
    contactForbidden: "Only the business owner can change these details.",
  },
  nav: {
    label: "Business pages",
    mobileLabel: "Quick navigation",
    moreLabel: "Other business pages",
    daily: "Daily",
    management: "Management",
    schedule: "Schedule",
    waitlist: "Waitlist",
    waitlistShort: "Waitlist",
    waitlistCount: "{count} waiting",
    services: "Services",
    qr: "QR Code",
    more: "More",
    close: "Close",
    team: "Team",
    calendar: "Calendar",
    billing: "Billing",
    audit: "Audit log",
    role: "Role:",
    roleOwner: "Owner",
    roleStaff: "Staff",
    refreshFailed: "Refresh failed. The information shown may be out of date.",
  },
  team: {
    title: "Team",
    loading: "Loading the team…",
    loadFailed: "Could not load the team. Check your connection and try again.",
    ownerOnly: "Only the business owner can invite or remove team members.",
    membersTitle: "Active members",
    you: "You",
    memberSince: "Member since: {date}",
    remove: "Remove",
    removeQuestion:
      "Remove {email} from the team? They will no longer have access to the business.",
    removeConfirm: "Confirm removal",
    removing: "Removing…",
    removed: "Removed from the team: {email}.",
    removeRefused: "This account cannot be removed from the team.",
    removeNotFound:
      "This account is no longer on the team. The list is being refreshed.",
    removeUncertain:
      "We could not confirm the removal. Check your connection, then check the list before trying again.",
    inviteTitle: "Invite a member",
    inviteIntro:
      "They will be able to manage slots, the waitlist, services and the calendar, but not billing or the team.",
    email: "Email",
    invite: "Create invitation",
    inviting: "Creating invitation…",
    invited:
      "Invitation created for {email}. Copy its link from the pending invitations and send it to them.",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@example.ca.",
    errorPending:
      "An invitation is already pending for this email. Copy its link from the list, or revoke it to create another one.",
    errorEmailTaken:
      "An account already exists with this email. Use another address.",
    errorInvalid: "This email was rejected. Check it and try again.",
    inviteUncertain:
      "We could not confirm the invitation. Check your connection, then check the list before trying again.",
    invitationsTitle: "Pending invitations",
    invitationsEmpty: "No pending invitations.",
    invitationPending: "Pending",
    invitationExpired: "Expired",
    expiresAt: "Expires: {date}",
    copyInvite: "Copy invite link",
    inviteLink: "Invite link",
    revoke: "Revoke",
    revokeQuestion:
      "Revoke the invitation for {email}? Its link will stop working.",
    revokeConfirm: "Confirm revocation",
    revoking: "Revoking…",
    revoked: "Invitation revoked: {email}.",
    revokeNotFound:
      "This invitation is no longer pending. The list is being refreshed.",
    revokeUncertain:
      "We could not confirm the revocation. Check your connection, then check the list before trying again.",
    errorForbidden: "Only the business owner can do this.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  invite: {
    loading: "Loading your invitation…",
    title: "Join the {clinic} team",
    intro: "Choose a password to create your account.",
    clinic: "Business",
    email: "Email",
    expires: "Invitation valid until",
    password: "Password",
    passwordHint: "At least 8 characters.",
    confirmPassword: "Confirm password",
    submit: "Create my account",
    submitting: "Creating account…",
    opening: "Your account has been created. Opening the dashboard…",
    required: "This field is required.",
    passwordShort: "The password must be at least 8 characters long.",
    passwordMismatch: "The two passwords do not match.",
    login: "Sign in",
    retry: "Try again",
    notFoundTitle: "Invitation not found",
    notFoundText:
      "Check that the link is complete, or ask the business to send it to you again.",
    expiredTitle: "This invitation has expired",
    expiredText: "Ask the business owner to send you a new invitation.",
    revokedTitle: "This invitation has been revoked",
    revokedText:
      "This link can no longer be used to join the team. Contact the business owner if you have any questions.",
    usedTitle: "This invitation is no longer available",
    usedText:
      "It has already been used. If you created your account, sign in with your email and password.",
    errorTitle: "Something went wrong",
    errorLoad:
      "We could not display your invitation. Check your connection and try again.",
    sessionTitle: "Your account has been created",
    sessionText:
      "However, your session could not be opened. Check your connection and that your browser accepts cookies, then try again or sign in.",
    errorEmailTaken:
      "An account already exists with this email. Sign in, or ask the business to invite another address.",
    errorInvalid:
      "This password was rejected. Choose another one with at least 8 characters.",
    errorUncertain:
      "We could not confirm that your account was created. Check your connection and try again: if the account already exists, we will let you know.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    errorBusy:
      "The service is busy right now. Please try again in a few seconds.",
  },
  calendar: {
    title: "Calendar",
    loading: "Loading the calendar…",
    loadFailed:
      "Could not load the calendar. Check your connection and try again.",
    feedTitle: "Subscribe to the calendar",
    feedText:
      "Add this link to your calendar app to see the business's slots there. They update automatically.",
    feedPrivate:
      "This link is private: anyone who has it can see the business's slots.",
    feedUrl: "Private calendar link",
    timezone: "Business time zone",
    setupTitle: "How to add it",
    google: "Google Calendar",
    googleSteps:
      "On a computer, open Google Calendar.\nNext to “Other calendars”, click +, then “From URL”.\nPaste the link, then click “Add calendar”.",
    googleNote: "Google can take several hours to show changes.",
    apple: "Apple Calendar",
    appleSteps:
      "On a Mac, open Calendar, then File > New Calendar Subscription.\nOn an iPhone or iPad, open Calendar, tap Calendars, then add a subscription calendar.\nPaste the link and confirm the subscription.",
    outlook: "Outlook",
    outlookSteps:
      "Open the calendar in Outlook on the web.\nChoose “Add calendar”, then “Subscribe from web”.\nPaste the link, name the calendar, then import it.",
    outlookNote: "Outlook can take several hours to show changes.",
    rotate: "Regenerate link",
    rotateQuestion:
      "Regenerate the link? The current link will stop working immediately, and every subscribed calendar will have to be added again.",
    rotateConfirm: "Confirm regeneration",
    rotating: "Regenerating…",
    rotated:
      "The link has been regenerated. The old one no longer works: use the one shown above.",
    rotateOwnerOnly: "Only the business owner can regenerate this private link.",
    rotateUncertain:
      "We could not confirm the regeneration. Check your connection, refresh the page, then copy the link again.",
    importTitle: "Import an .ics file",
    importText:
      "Add upcoming appointments exported from another calendar as booked slots. Duplicates and past appointments are skipped.",
    noServices:
      "You need at least one service to import appointments. Create one in the Services section of the dashboard.",
    noServicesLink: "Go to services",
    practitioner: "Default practitioner (optional)",
    practitionerHint: "You can leave this blank if every event has a title.",
    source: "Appointments to import",
    chooseFile: "Choose an .ics file",
    changeFile: "Choose another file",
    fileHint: "256 KB maximum.",
    readingFile: "Reading the file…",
    fileSelected: "Selected file: {name}",
    clearFile: "Remove file",
    paste: "Or paste the contents of the .ics file",
    required: "This field is required.",
    contentRequired: "Choose an .ics file or paste its contents below.",
    contentTooLarge:
      "This content is larger than 256 KB. Export a shorter period and try again.",
    contentInvalid:
      "This content is not an .ics calendar. It must contain BEGIN:VCALENDAR.",
    fileUnreadable: "Could not read this file. Choose it again.",
    submit: "Import appointments",
    submitting: "Importing…",
    resultTitle: "Import complete",
    resultNone: "No new slots were added.",
    resultSome: "The new slots are in the dashboard.",
    imported: "Imported",
    skippedDuplicates: "Duplicates skipped",
    skippedPast: "Past skipped",
    viewSlots: "View slots",
    errorInvalid:
      "The import was rejected. Check that the content is a valid .ics calendar of 256 KB or less. If some events have no title, enter a practitioner.",
    errorNotFound:
      "This service could not be found. Choose another one from the refreshed list.",
    errorUncertain:
      "We could not confirm the import. Check your connection and try again: slots already imported will be skipped.",
    errorForbidden: "You don't have access to this business's calendar.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  billing: {
    title: "Billing",
    loading: "Loading billing…",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    retry: "Try again",
    loadFailed: "Could not load billing. Check your connection and try again.",
    refreshFailed:
      "Refresh failed. The information shown may be out of date.",
    checkoutSuccess:
      "Thank you! Your subscription will be up to date in a few moments. If the status below has not changed, refresh the page.",
    checkoutCancel:
      "The payment was not completed. You can choose a plan whenever you like.",
    notConfigured:
      "Stripe is not configured in this environment yet, so online payment is unavailable for now. Your data and dashboard remain accessible.",
    ownerOnly:
      "Only the business owner can manage billing and the subscription. You are viewing this page in read-only mode.",
    statusTitle: "Your subscription",
    adminAccountTitle: "Administrator account — no subscription required",
    adminAccountText: "All features stay on, with no trial or billing.",
    errorAdminAccount: "This administrator account doesn't need a subscription.",
    statusTrialing: "Free trial",
    statusTrialOver: "Trial ended",
    statusActive: "Active",
    statusPastDue: "Payment overdue",
    statusCanceled: "Canceled",
    trialDaysOne: "{count} day left in your free trial.",
    trialDaysMany: "{count} days left in your free trial.",
    trialOverText:
      "0 days left in your free trial. Choose a plan to keep offering cancellations to your waitlist.",
    activeText: "Your subscription is in good standing.",
    pastDueText:
      "Your last payment failed. Update your payment method to keep offering cancellations to your waitlist.",
    canceledText:
      "Your subscription is canceled. Choose a plan to subscribe again.",
    currentPlan: "Plan",
    trialEnd: "Trial ends",
    periodEnd: "Current period ends",
    planTrial: "Trial",
    planSolo: "Solo",
    planClinic: "Clinic",
    manage: "Manage billing",
    roiTitle: "What CréneauLibre brings you",
    filledSlots: "Slots filled this month",
    savedRevenue: "Revenue saved this month",
    activeWaitlist: "Clients on the waitlist",
    plansTitle: "Plans",
    priceSolo: "$29 CAD / month",
    priceClinic: "$49 CAD / month",
    current: "Current plan",
    subscribe: "Subscribe",
    managePlan: "Manage in billing portal",
    upgrade: "Upgrade",
    downgrade: "Switch to this plan",
    redirecting: "Opening Stripe…",
    errorForbidden: "You don't have access to this business's billing.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorNoCustomer:
      "This business has no billing account yet. Choose a plan first.",
    errorAlreadySubscribed:
      "This business already has a running subscription. Use “Manage billing” to change plans or update your payment in the billing portal.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  audit: {
    title: "Audit log",
    intro: "See who did what in your business. Times are Toronto times.",
    loading: "Loading the audit log…",
    loadFailed:
      "Could not load the audit log. Check your connection and try again.",
    restrictedTitle: "Only the owner has access",
    restrictedText:
      "The audit log is reserved for the business owner. If you need something from it, please ask them.",
    backToDashboard: "Back to the dashboard",
    filtersTitle: "Filters",
    filterAction: "Action",
    allActions: "All actions",
    filterEntity: "Item type",
    allEntities: "All types",
    from: "From",
    to: "To",
    rangeInvalid: "Choose a date on or after the start date.",
    resetFilters: "Reset filters",
    eventsTitle: "Events",
    empty: "No events yet. Your team's next actions will appear here.",
    emptyFiltered: "No events match these filters.",
    columnDate: "Date and time",
    columnActor: "Actor",
    columnAction: "Action",
    columnEntity: "Item",
    columnDetails: "Details",
    system: "System",
    patientStop: "Patient (STOP)",
    patientStart: "Patient (START)",
    carrier: "Carrier (21610)",
    patientLink: "Patient (unsubscribe link)",
    pagination: "Audit log pagination",
    totalOne: "{count} event",
    totalMany: "{count} events",
    pageOf: "Page {page} / {total}",
    previous: "Previous",
    next: "Next",
    actions: {
      SLOT_CREATED: "Slot created",
      SLOT_UPDATED: "Slot updated",
      SLOT_DELETED: "Slot deleted",
      SLOT_CANCELLED: "Slot cancelled",
      STAFF_INVITED: "Member invited",
      STAFF_INVITATION_REVOKED: "Invitation revoked",
      STAFF_INVITATION_ACCEPTED: "Invitation accepted",
      STAFF_REMOVED: "Member removed",
      SERVICE_CREATED: "Service created",
      SERVICE_UPDATED: "Service updated",
      SERVICE_PRICE_CHANGED: "Price changed",
      SERVICE_DELETED: "Service deleted",
      WAITLIST_ENTRY_DELETED: "Waitlist entry deleted",
      WAITLIST_CONSENT_RECORDED: "Consent recorded when added",
      WAITLIST_CONSENT_ATTESTED: "Consent confirmed by the business",
      WAITLIST_SMS_OPTED_OUT: "Unsubscribed from SMS (STOP)",
      WAITLIST_SMS_OPTED_IN: "SMS opt-out cancelled (START)",
      WAITLIST_SMS_CARRIER_OPT_OUT_21610: "SMS blocked by the carrier (21610)",
      WAITLIST_EMAIL_UNSUBSCRIBED: "Unsubscribed from emails",
      CLINIC_CONTACT_UPDATED: "Business contact details updated",
    },
    entities: {
      SLOT: "Slot",
      SERVICE: "Service",
      STAFF_INVITATION: "Invitation",
      USER: "User account",
      WAITLIST_ENTRY: "Waitlist entry",
      CLINIC: "Business",
    },
    statuses: {
      BOOKED: "Booked",
      OPEN: "Open",
      CLAIMED: "Claimed",
      EXPIRED: "Expired",
      WAITING: "Waiting",
      NOTIFIED: "Notified",
      CANCELLED: "Cancelled",
      PENDING: "Pending",
      ACCEPTED: "Accepted",
      REVOKED: "Revoked",
    },
    waitlistStatuses: {
      CLAIMED: "Got a slot",
    },
    sources: {
      ICS_IMPORT: ".ics import",
      TWILIO_WEBHOOK: "Text message reply",
      TWILIO_21610: "Message refused by Twilio (error 21610)",
      PUBLIC_UNSUBSCRIBE: "Unsubscribe link",
    },
    channel: "Channel: {channel}",
    priceChange: "{service}: {change}",
    minutes: "{count} min",
    offersOne: "{count} offer sent",
    offersMany: "{count} offers sent",
    serviceNumber: "Service #{id}",
  },
  adminStats: {
    title: "Statistics",
    loading: "Loading…",
    loadFailed: "Could not load this page. Check your connection and try again.",
    refreshFailed: "Refresh failed. The figures shown may be out of date.",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    retry: "Try again",
    generatedAt: "Generated on {date}",
    totalsTitle: "Totals",
    realClinics: "Real businesses",
    internalClinics: "Internal / test businesses",
    activeDemos: "Active demos",
    demoTitle: "Demo sessions",
    last7Days: "Last 7 days",
    last30Days: "Last 30 days",
    chartTitle: "Sessions per day",
    chartLabel:
      "Bar chart of the demo sessions per day, from {start} to {end} (highest: {max} per day)",
    dailyValues: "Show the daily values",
    scrollableTable: "Scrollable table: {title}",
    noRealClinics: "No real businesses yet",
    noInternalClinics: "No internal or test businesses.",
    columnName: "Name",
    columnCreatedAt: "Signed up",
    columnPlan: "Plan / status",
    columnUsers: "Users",
    columnServices: "Services",
    columnSlots: "Slots",
    columnWaitlist: "Waitlist",
    columnOffersSent: "Offers sent",
    columnOffersClaimed: "Offers claimed",
    columnLastActivity: "Last activity",
  },
};

export const dictionaries = { fr, en };

export type Lang = keyof typeof dictionaries;

export const LANGS: readonly Lang[] = ["fr", "en"];
export const DEFAULT_LANG: Lang = "fr";
