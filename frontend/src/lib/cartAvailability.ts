import type { CartItemResponse } from "../types/shared";

export type CartLineState =
  /** Can be bought as it is. */
  | "available"
  /** No longer on public sale (unpublished, or its organization is not active). Cannot be fixed by the customer. */
  | "unsold"
  /** Still on sale but the stock no longer covers the quantity. Lowering the quantity can fix it. */
  | "out-of-stock";

/**
 * Classifies a cart line from the server's `available` flag. `available` is absent only from servers older than
 * the flag, so a missing value means the line is fine.
 */
export function cartLineState(item: Pick<CartItemResponse, "available" | "quantity" | "merch">): CartLineState {
  if (item.available !== false) return "available";
  if (item.merch.status !== "PUBLISHED" || item.merch.stock >= item.quantity) return "unsold";
  return "out-of-stock";
}

export const CART_LINE_LABELS: Record<Exclude<CartLineState, "available">, string> = {
  unsold: "Không còn bán",
  "out-of-stock": "Hết hàng",
};

/** Lines that block checkout. The backend checks out the whole cart or nothing, so one such line fails it all. */
export function blockingCartLines(items: ReadonlyArray<CartItemResponse>): CartItemResponse[] {
  return items.filter((item) => cartLineState(item) !== "available");
}

/** Units that will actually be ordered: lines that cannot be bought are not counted. */
export function purchasableQuantity(items: ReadonlyArray<CartItemResponse>): number {
  return items.reduce((sum, item) => (cartLineState(item) === "available" ? sum + item.quantity : sum), 0);
}
