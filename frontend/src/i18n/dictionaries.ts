const fr = {
  header: {
    home: "CréneauLibre, accueil",
    login: "Espace clinique",
    dashboard: "Tableau de bord",
    language: "Langue",
  },
  home: {
    title: "Un rendez-vous annulé trouve preneur tout seul.",
    intro:
      "CréneauLibre propose automatiquement chaque annulation à votre liste d'attente, par SMS ou courriel. Le premier patient qui répond obtient la place.",
    cta: "Commencer avec ma clinique",
    howLink: "Voir comment ça marche",
    demoTitle: "Exemple d'une journée",
    demoBooked: "Réservé",
    demoCancelled: "Annulé",
    demoFilled: "Repris par la liste d'attente",
    demoServiceA: "Nettoyage dentaire",
    demoServiceB: "Examen annuel",
    demoServiceC: "Physiothérapie",
    clinicsTitle: "Pour les cliniques",
    clinicsText:
      "Plus besoin d'appeler les patients un par un. Vous annulez le rendez-vous, la liste d'attente est prévenue.",
    patientsTitle: "Pour les patients",
    patientsText:
      "Un clic depuis le SMS ou le courriel suffit, sans créer de compte. Premier arrivé, premier servi, et jamais de double réservation.",
    howTitle: "Comment ça marche",
    step1Title: "Un rendez-vous est annulé",
    step1Text: "La clinique libère le créneau dans CréneauLibre.",
    step2Title: "La liste d'attente est prévenue",
    step2Text:
      "Les patients qui attendent ce service reçoivent un lien personnel par SMS ou courriel.",
    step3Title: "Le premier qui clique l'obtient",
    step3Text:
      "Le créneau lui est attribué. Les autres voient aussitôt qu'il n'est plus libre.",
  },
  auth: {
    title: "Espace clinique",
    modes: "Connexion ou inscription",
    loginTab: "Connexion",
    registerTab: "Inscription",
    clinicName: "Nom de la clinique",
    email: "Courriel",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    loginSubmit: "Se connecter",
    loginLoading: "Connexion en cours…",
    registerSubmit: "Créer le compte",
    registerLoading: "Création du compte…",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@clinique.ca.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    errorCredentials: "Courriel ou mot de passe incorrect.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous plutôt.",
    errorClinicTaken:
      "Une clinique est déjà inscrite sous ce nom. Choisissez un autre nom, par exemple en ajoutant votre quartier ou votre ville.",
    errorConflict:
      "Ces informations sont déjà utilisées par un autre compte. Modifiez le nom de la clinique ou le courriel, ou connectez-vous.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    redirecting: "Ouverture du tableau de bord…",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorSessionOpen:
      "Vos identifiants sont acceptés, mais votre session n'a pas pu s'ouvrir. Vérifiez votre connexion et que votre navigateur accepte les témoins (cookies), puis connectez-vous de nouveau.",
    sessionUnavailable:
      "Impossible de vérifier votre session. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  claim: {
    loading: "Chargement de votre offre…",
    title: "Un créneau s'est libéré",
    intro: "Réclamez-le vite : la première personne qui répond l'obtient.",
    clinic: "Clinique",
    service: "Service",
    practitioner: "Praticien",
    date: "Date",
    time: "Heure",
    expires: "Offre valable jusqu'au",
    submit: "Réclamer ce créneau",
    submitting: "Réservation en cours…",
    confirmedTitle: "Votre rendez-vous est confirmé",
    confirmedText: "Le créneau est à vous. Notez bien la date et l'heure.",
    takenTitle: "Ce créneau est déjà pris",
    takenText:
      "Une autre personne a été plus rapide. Vous n'avez rien à faire.",
    expiredTitle: "Cette offre a expiré",
    expiredText: "Ce lien ne permet plus de réclamer le créneau.",
    ineligibleTitle: "Cette offre n'est plus disponible pour vous",
    ineligibleText:
      "Votre inscription sur la liste d'attente a été annulée ou a déjà obtenu un créneau. Ce lien ne permet plus de réclamer ce créneau. Contactez la clinique si vous avez des questions.",
    notFoundTitle: "Offre introuvable",
    notFoundText:
      "Vérifiez que le lien du SMS ou du courriel est complet, puis ouvrez-le de nouveau.",
    errorTitle: "Une erreur est survenue",
    errorLoadText:
      "Impossible d'afficher votre offre. Vérifiez votre connexion et réessayez.",
    errorClaimText:
      "Nous n'avons pas pu confirmer la réservation. Vérifiez votre connexion et réessayez.",
    unconfirmed:
      "Votre tentative précédente n'a pas pu être confirmée. Le créneau est toujours offert : vous pouvez réessayer.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    retry: "Réessayer",
  },
  publicWaitlist: {
    loading: "Chargement de la liste d'attente…",
    title: "Liste d'attente de {clinic}",
    intro:
      "Si un rendez-vous est annulé, vous recevez une alerte rapide avec un lien pour prendre la place. Aucun compte à créer.",
    clinic: "Clinique",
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
    consent:
      "J'autorise {clinic} à m'envoyer des alertes par SMS ou courriel quand un créneau se libère. Répondez STOP pour vous désinscrire.",
    submit: "M'inscrire à la liste d'attente",
    submitting: "Inscription en cours…",
    required: "Ce champ est requis.",
    serviceRequired: "Choisissez un service.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89.",
    consentRequired:
      "Cochez cette case pour que la clinique puisse vous prévenir.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNotFound:
      "Cette clinique ou ce service est introuvable. Rechargez la clinique pour voir les services offerts.",
    errorUncertain:
      "Nous n'avons pas pu confirmer votre inscription. Vérifiez votre connexion et réessayez : si elle est déjà enregistrée, nous vous le dirons.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    reloadClinic: "Recharger la clinique",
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
      "Tout est en ordre : votre inscription est bien enregistrée. La clinique vous préviendra si un créneau se libère.",
    closedTitle: "La liste d'attente n'est pas encore ouverte",
    closedText:
      "{clinic} n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez la clinique.",
    notFoundTitle: "Clinique introuvable",
    notFoundText:
      "Vérifiez que le lien est complet, ou demandez à votre clinique de vous l'envoyer de nouveau.",
    loadErrorTitle: "Une erreur est survenue",
    loadErrorText:
      "Impossible d'afficher la liste d'attente. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  dashboard: {
    title: "Tableau de bord",
    loading: "Chargement du tableau de bord…",
    signedInAs: "Compte :",
    logout: "Déconnexion",
    loggingOut: "Déconnexion en cours…",
    billing: "Facturation",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    refreshFailed:
      "L'actualisation a échoué. Les listes affichées ne sont peut-être plus à jour.",
    loadFailed:
      "Impossible de charger le tableau de bord. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
    sections: "Sections du tableau de bord",
    slotsTab: "Créneaux",
    waitlistTab: "Liste d'attente",
    servicesTab: "Services",
    service: "Service",
    servicePlaceholder: "Choisir un service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Ajoutez d'abord un service dans la section Services.",
    optional: "facultatif",
    required: "Ce champ est requis.",
    errorSession: "Votre session a expiré. Reconnectez-vous.",
    errorForbidden: "Vous n'avez pas accès à ces données de clinique.",
    errorSubscription:
      "Cette action exige un abonnement actif. Consultez la page Facturation.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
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
    filterLabel: "Filtrer par statut",
    filterAll: "Tous",
    slotBooked: "Réservé",
    slotOpen: "Libre",
    slotClaimed: "Repris",
    slotExpired: "Expiré",
    slotsEmpty: "Aucun créneau pour l'instant.",
    slotsEmptyFilter: "Aucun créneau avec ce statut.",
    addSlot: "Ajouter un créneau",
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
    cancelSlot: "Annuler le rendez-vous",
    back: "Retour",
    cancelQuestion:
      "Annuler ce rendez-vous ? Le créneau sera aussitôt offert à la liste d'attente.",
    cancelConfirm: "Confirmer l'annulation",
    cancelling: "Annulation…",
    cancelDone: "Rendez-vous annulé : {details}.",
    offersNone: "Aucune offre envoyée : personne n'attend pour ce service.",
    offersOne: "{count} offre envoyée à la liste d'attente.",
    offersMany: "{count} offres envoyées à la liste d'attente.",
    cancelConflict:
      "Ce rendez-vous ne peut plus être annulé. Vérifiez son statut dans la liste.",
    cancelUncertain:
      "Nous n'avons pas pu confirmer l'annulation. Vérifiez votre connexion, puis le statut du créneau avant de réessayer.",
    offers: "Offres",
    offersLoading: "Chargement des offres…",
    offersEmpty: "Aucune offre pour ce créneau",
    offersFailed:
      "Impossible de charger les offres. Vérifiez votre connexion et réessayez.",
    offersNotFound:
      "Ce créneau est introuvable. Actualisez le tableau de bord.",
    offersRefresh: "Actualiser les offres",
    offerPending: "En attente",
    offerClaimed: "Créneau obtenu",
    offerExpired: "Expirée",
    offerSuperseded: "Créneau déjà pris",
    offerSentAt: "Envoi : {date}",
    offerExpiresAt: "Expiration : {date}",
    copyLink: "Copier le lien",
    copied: "Copié !",
    copyFailed:
      "La copie automatique n'a pas fonctionné. Sélectionnez le lien ci-dessous et copiez-le.",
    offerLink: "Lien de réclamation",
    openLink: "Ouvrir le lien",
    newTab: "nouvel onglet",
    publicLinkTitle: "Lien public liste d'attente",
    publicLinkText:
      "Partagez ce lien avec vos patients pour qu'ils s'inscrivent eux-mêmes.",
    waitlistEmpty: "Personne n'est en attente pour l'instant.",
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
    addEntry: "Ajouter un patient",
    addingEntry: "Ajout du patient…",
    entryAdded: "Le patient est ajouté à la liste d'attente.",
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
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89.",
    servicesEmpty: "Aucun service pour l'instant.",
    addService: "Ajouter un service",
    addingService: "Ajout du service…",
    serviceAdded: "Le service est ajouté.",
    serviceName: "Nom du service",
    duration: "Durée en minutes",
    durationInvalid: "Entrez un nombre entier de minutes supérieur à 0.",
    minutes: "{count} min",
  },
  billing: {
    title: "Facturation",
    back: "Retour au tableau de bord",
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
    statusTitle: "Votre abonnement",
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
    activeWaitlist: "Inscriptions actives sur la liste d'attente",
    plansTitle: "Forfaits",
    priceSolo: "29 $ CA / mois",
    priceClinic: "49 $ CA / mois",
    current: "Forfait actuel",
    subscribe: "S'abonner",
    managePlan: "Gérer dans le portail",
    upgrade: "Passer à ce forfait",
    downgrade: "Passer à ce forfait",
    redirecting: "Ouverture de Stripe…",
    errorForbidden: "Vous n'avez pas accès à la facturation de cette clinique.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorNoCustomer:
      "Aucun compte de facturation n'existe encore pour cette clinique. Choisissez d'abord un forfait.",
    errorAlreadySubscribed:
      "Un abonnement est déjà en cours pour cette clinique. Utilisez « Gérer mon abonnement » pour changer de forfait ou mettre à jour votre paiement dans le portail de facturation.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
};

export type Dictionary = typeof fr;

const en: Dictionary = {
  header: {
    home: "CréneauLibre, home",
    login: "Clinic sign-in",
    dashboard: "Dashboard",
    language: "Language",
  },
  home: {
    title: "Cancelled appointments that fill themselves.",
    intro:
      "CréneauLibre automatically offers every cancellation to your waitlist by text or email. The first patient to respond gets the spot.",
    cta: "Get started with my clinic",
    howLink: "See how it works",
    demoTitle: "Example of a day",
    demoBooked: "Booked",
    demoCancelled: "Cancelled",
    demoFilled: "Filled from the waitlist",
    demoServiceA: "Dental cleaning",
    demoServiceB: "Annual exam",
    demoServiceC: "Physiotherapy",
    clinicsTitle: "For clinics",
    clinicsText:
      "No more calling patients one by one. You cancel the appointment, and the waitlist is notified.",
    patientsTitle: "For patients",
    patientsText:
      "One click from the text or email is enough, with no account to create. First come, first served, and never a double booking.",
    howTitle: "How it works",
    step1Title: "An appointment is cancelled",
    step1Text: "The clinic releases the slot in CréneauLibre.",
    step2Title: "The waitlist is notified",
    step2Text:
      "Patients waiting for that service receive a personal link by text or email.",
    step3Title: "The first to click gets it",
    step3Text:
      "The slot is theirs. Everyone else sees right away that it is no longer available.",
  },
  auth: {
    title: "Clinic sign-in",
    modes: "Sign in or sign up",
    loginTab: "Sign in",
    registerTab: "Sign up",
    clinicName: "Clinic name",
    email: "Email",
    password: "Password",
    passwordHint: "At least 8 characters.",
    loginSubmit: "Sign in",
    loginLoading: "Signing in…",
    registerSubmit: "Create account",
    registerLoading: "Creating account…",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@clinic.ca.",
    passwordShort: "The password must be at least 8 characters long.",
    errorCredentials: "Incorrect email or password.",
    errorEmailTaken:
      "An account already exists with this email. Sign in instead.",
    errorClinicTaken:
      "A clinic is already registered under this name. Choose another name, for example by adding your neighbourhood or city.",
    errorConflict:
      "This information is already used by another account. Change the clinic name or the email, or sign in.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    redirecting: "Opening the dashboard…",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorSessionOpen:
      "Your credentials were accepted, but your session could not be opened. Check your connection and that your browser accepts cookies, then sign in again.",
    sessionUnavailable:
      "We could not check your session. Check your connection and try again.",
    retry: "Try again",
  },
  claim: {
    loading: "Loading your offer…",
    title: "A slot has opened up",
    intro: "Claim it soon: the first person to respond gets it.",
    clinic: "Clinic",
    service: "Service",
    practitioner: "Practitioner",
    date: "Date",
    time: "Time",
    expires: "Offer valid until",
    submit: "Claim this slot",
    submitting: "Booking…",
    confirmedTitle: "Your appointment is confirmed",
    confirmedText: "The slot is yours. Make a note of the date and time.",
    takenTitle: "This slot is already taken",
    takenText: "Someone else was faster. There is nothing you need to do.",
    expiredTitle: "This offer has expired",
    expiredText: "This link can no longer be used to claim the slot.",
    ineligibleTitle: "This offer is no longer available to you",
    ineligibleText:
      "Your waitlist registration was cancelled or has already been used to get a slot. This link can no longer be used to claim this slot. Contact the clinic if you have any questions.",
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
    retry: "Try again",
  },
  publicWaitlist: {
    loading: "Loading the waitlist…",
    title: "{clinic} waitlist",
    intro:
      "If an appointment is cancelled, you get a quick alert with a link to take the spot. No account to create.",
    clinic: "Clinic",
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
    consent:
      "I authorize {clinic} to send me alerts by text message or email when a slot opens up. Reply STOP to unsubscribe.",
    submit: "Join the waitlist",
    submitting: "Joining…",
    required: "This field is required.",
    serviceRequired: "Choose a service.",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89.",
    consentRequired: "Check this box so the clinic can notify you.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNotFound:
      "This clinic or service could not be found. Reload the clinic to see the services it offers.",
    errorUncertain:
      "We could not confirm that you joined. Check your connection and try again: if you are already on the list, we will let you know.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    reloadClinic: "Reload the clinic",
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
    closedTitle: "The waitlist is not open yet",
    closedText:
      "{clinic} has no services available online right now. Check back later or contact the clinic.",
    notFoundTitle: "Clinic not found",
    notFoundText:
      "Check that the link is complete, or ask your clinic to send it to you again.",
    loadErrorTitle: "Something went wrong",
    loadErrorText:
      "We could not display the waitlist. Check your connection and try again.",
    retry: "Try again",
  },
  dashboard: {
    title: "Dashboard",
    loading: "Loading the dashboard…",
    signedInAs: "Account:",
    logout: "Sign out",
    loggingOut: "Signing out…",
    billing: "Billing",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    refreshFailed: "Refresh failed. The lists shown may be out of date.",
    loadFailed:
      "Could not load the dashboard. Check your connection and try again.",
    retry: "Try again",
    sections: "Dashboard sections",
    slotsTab: "Slots",
    waitlistTab: "Waitlist",
    servicesTab: "Services",
    service: "Service",
    servicePlaceholder: "Choose a service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Add a service in the Services section first.",
    optional: "optional",
    required: "This field is required.",
    errorSession: "Your session has expired. Sign in again.",
    errorForbidden: "You don't have access to this clinic's data.",
    errorSubscription:
      "This action requires an active subscription. See the Billing page.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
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
    filterLabel: "Filter by status",
    filterAll: "All",
    slotBooked: "Booked",
    slotOpen: "Open",
    slotClaimed: "Claimed",
    slotExpired: "Expired",
    slotsEmpty: "No slots yet.",
    slotsEmptyFilter: "No slots with this status.",
    addSlot: "Add a slot",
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
    cancelSlot: "Cancel appointment",
    back: "Go back",
    cancelQuestion:
      "Cancel this appointment? The slot will be offered to the waitlist right away.",
    cancelConfirm: "Confirm cancellation",
    cancelling: "Cancelling…",
    cancelDone: "Appointment cancelled: {details}.",
    offersNone: "No offers sent: nobody is waiting for this service.",
    offersOne: "{count} offer sent to the waitlist.",
    offersMany: "{count} offers sent to the waitlist.",
    cancelConflict:
      "This appointment can no longer be cancelled. Check its status in the list.",
    cancelUncertain:
      "We could not confirm the cancellation. Check your connection, then check the slot's status before trying again.",
    offers: "Offers",
    offersLoading: "Loading offers…",
    offersEmpty: "No offers for this slot",
    offersFailed:
      "Could not load the offers. Check your connection and try again.",
    offersNotFound: "This slot could not be found. Refresh the dashboard.",
    offersRefresh: "Refresh offers",
    offerPending: "Pending",
    offerClaimed: "Got the slot",
    offerExpired: "Expired",
    offerSuperseded: "Slot already taken",
    offerSentAt: "Sent: {date}",
    offerExpiresAt: "Expires: {date}",
    copyLink: "Copy link",
    copied: "Copied!",
    copyFailed:
      "Automatic copying did not work. Select the link below and copy it.",
    offerLink: "Claim link",
    openLink: "Open link",
    newTab: "new tab",
    publicLinkTitle: "Public waitlist link",
    publicLinkText:
      "Share this link with your patients so they can sign up themselves.",
    waitlistEmpty: "Nobody is waiting right now.",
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
    addEntry: "Add a patient",
    addingEntry: "Adding patient…",
    entryAdded: "The patient has been added to the waitlist.",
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
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89.",
    servicesEmpty: "No services yet.",
    addService: "Add a service",
    addingService: "Adding service…",
    serviceAdded: "The service has been added.",
    serviceName: "Service name",
    duration: "Duration in minutes",
    durationInvalid: "Enter a whole number of minutes greater than 0.",
    minutes: "{count} min",
  },
  billing: {
    title: "Billing",
    back: "Back to dashboard",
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
    statusTitle: "Your subscription",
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
    activeWaitlist: "Active waitlist entries",
    plansTitle: "Plans",
    priceSolo: "$29 CAD / month",
    priceClinic: "$49 CAD / month",
    current: "Current plan",
    subscribe: "Subscribe",
    managePlan: "Manage in billing portal",
    upgrade: "Upgrade",
    downgrade: "Switch to this plan",
    redirecting: "Opening Stripe…",
    errorForbidden: "You don't have access to this clinic's billing.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorNoCustomer:
      "This clinic has no billing account yet. Choose a plan first.",
    errorAlreadySubscribed:
      "This clinic already has a running subscription. Use “Manage billing” to change plans or update your payment in the billing portal.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
};

export const dictionaries = { fr, en };

export type Lang = keyof typeof dictionaries;

export const LANGS: readonly Lang[] = ["fr", "en"];
export const DEFAULT_LANG: Lang = "fr";
