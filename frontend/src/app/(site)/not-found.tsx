import { NotFoundContent } from "@/components/NotFoundContent";

/**
 * For notFound() called by a page of this group. The root not-found would be
 * shown inside the layout of the group, and repeat the header.
 */
export default function SiteNotFound() {
  return <NotFoundContent />;
}
