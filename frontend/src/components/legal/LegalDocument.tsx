import { Fragment } from "react";
import type { LegalContent } from "@/i18n/legal";
import { CONTACT_EMAIL } from "@/lib/contact";
import { textLink } from "../styles";

/** Readable layout shared by the privacy policy and the terms. */
export function LegalDocument({ content }: { content: LegalContent }) {
  return (
    <article className="mx-auto w-full max-w-3xl px-4 py-10 sm:px-6 sm:py-16">
      <h1 className="text-3xl font-bold tracking-tight text-balance sm:text-4xl">
        {content.title}
      </h1>
      <p className="mt-3 text-sm text-stone-600">{content.updated}</p>
      <p className="mt-6 text-lg text-stone-700">
        <LegalText text={content.intro} />
      </p>
      {content.sections.map(({ title, blocks }) => (
        <section
          key={title}
          className="mt-10 border-t border-stone-200 pt-8 leading-relaxed text-stone-700"
        >
          <h2 className="text-xl font-semibold tracking-tight text-balance text-stone-900 sm:text-2xl">
            {title}
          </h2>
          {blocks.map((block, index) =>
            typeof block === "string" ? (
              <p key={index} className="mt-4">
                <LegalText text={block} />
              </p>
            ) : (
              <ul
                key={index}
                className="mt-4 list-disc space-y-2 pl-5 marker:text-teal-700"
              >
                {block.map(({ term, text }) => (
                  <li key={text}>
                    {term && (
                      <>
                        <strong className="font-semibold text-stone-900">
                          {term}
                        </strong>
                        {content.termSeparator ?? " – "}
                      </>
                    )}
                    <LegalText text={text} />
                  </li>
                ))}
              </ul>
            ),
          )}
        </section>
      ))}
    </article>
  );
}

/** Turns each mention of the contact address into a link. */
function LegalText({ text }: { text: string }) {
  return text.split(CONTACT_EMAIL).map((part, index) => (
    <Fragment key={index}>
      {index > 0 && (
        <a
          href={`mailto:${CONTACT_EMAIL}`}
          className={`${textLink} break-words`}
        >
          {CONTACT_EMAIL}
        </a>
      )}
      {part}
    </Fragment>
  ));
}
