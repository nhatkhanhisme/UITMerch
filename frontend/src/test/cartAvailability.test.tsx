import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { AxiosError, type AxiosResponse } from "axios";
import { CartPage } from "../pages/CartPage";
import { getApiErrorMessage } from "../api/auth";
import { blockingCartLines, cartLineState, purchasableQuantity } from "../lib/cartAvailability";
import { useAuthStore } from "../stores/authStore";
import * as cartApi from "../api/cart";
import type { ApiResponse, CartItemResponse, CartResponse, MerchResponse } from "../types/shared";

vi.mock("../api/cart");
vi.mock("../api/campaigns", () => ({ getPurchaseContext: vi.fn(async () => ({ reservationRequired: false })) }));
vi.mock("../api/profile", () => ({ getCustomerProfile: vi.fn(async () => ({ data: { fullName: "Buyer", phone: "0900" } })) }));
vi.mock("../components/ui/ShaderBackground", () => ({ ShaderBackground: () => null }));

function merch(id: string, name: string, over: Partial<MerchResponse> = {}): MerchResponse {
  return { id, orgId: "org", name, price: 100000, stock: 10, status: "PUBLISHED", images: [], ...over };
}
function line(id: string, m: MerchResponse, quantity: number, available?: boolean): CartItemResponse {
  return { id, cartId: "cart", merch: m, quantity, subtotal: (m.price ?? 0) * quantity, available };
}
function cart(items: CartItemResponse[], totalAmount: number): CartResponse {
  return { id: "cart", userId: "u", status: "ACTIVE", items, totalAmount };
}
function ok(data: CartResponse): ApiResponse<CartResponse> { return { message: "OK", data }; }

const good = line("l-good", merch("m-good", "Áo CLB"), 2, true);
const hidden = line("l-hidden", merch("m-hidden", "Móc khóa đã ẩn", { status: "PUBLISHED" }), 1, false); // stock covers it => org no longer public
const drafted = line("l-draft", merch("m-draft", "Bản nháp", { status: "DRAFT" }), 1, false);
const short = line("l-short", merch("m-short", "Sticker", { stock: 1 }), 3, false);

describe("cartLineState", () => {
  it("treats a missing flag as available (older servers)", () => {
    expect(cartLineState(line("a", merch("a", "A"), 1, undefined))).toBe("available");
    expect(cartLineState(good)).toBe("available");
  });
  it("tells 'no longer sold' from 'out of stock'", () => {
    expect(cartLineState(hidden)).toBe("unsold");   // public stock is fine, so the organization must be hidden
    expect(cartLineState(drafted)).toBe("unsold");  // not published
    expect(cartLineState(short)).toBe("out-of-stock");
  });
  it("blocks checkout on any non-available line and counts only purchasable units", () => {
    expect(blockingCartLines([good, hidden, short]).map((i) => i.id)).toEqual(["l-hidden", "l-short"]);
    expect(purchasableQuantity([good, hidden, short])).toBe(2);
  });
});

describe("add-to-cart 404 for hidden merch", () => {
  it("is translated to a specific Vietnamese message instead of the generic one", () => {
    const response = { status: 404, data: { message: "Merch item not found with identifier: 123" }, statusText: "", headers: {}, config: {} } as AxiosResponse;
    const error = new AxiosError("Request failed", "ERR_BAD_REQUEST", undefined, undefined, response);
    expect(getApiErrorMessage(error, "Không thể thêm vào giỏ hàng.")).toBe("Sản phẩm không còn được bán.");
  });
  it("leaves other not-found messages on the generic text", () => {
    const response = { status: 404, data: { message: "Active cart not found for this user." }, statusText: "", headers: {}, config: {} } as AxiosResponse;
    const error = new AxiosError("Request failed", "ERR_BAD_REQUEST", undefined, undefined, response);
    expect(getApiErrorMessage(error)).toBe("Không tìm thấy thông tin yêu cầu. Vui lòng thử lại.");
  });
});

describe("CartPage with unavailable lines", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    useAuthStore.setState({ user: { id: "u", email: "u@uit.edu.vn", fullName: "Buyer", role: "CUSTOMER", isVerified: true } });
  });
  const mount = () => render(<MemoryRouter><CartPage /></MemoryRouter>);
  const orderButton = () => screen.getByRole("button", { name: "Đặt hàng" }) as HTMLButtonElement;

  it("labels and dims unavailable lines, freezes their quantity, shows the server total and blocks checkout", async () => {
    vi.mocked(cartApi.getCart).mockResolvedValue(ok(cart([good, hidden, short], 123456)));
    mount();
    await screen.findByText("Áo CLB");

    expect(screen.getByText("Không còn bán")).toBeTruthy();
    expect(screen.getByText("Hết hàng")).toBeTruthy();
    const hiddenRow = document.querySelector('[data-line-state="unsold"]') as HTMLElement;
    const shortRow = document.querySelector('[data-line-state="out-of-stock"]') as HTMLElement;
    expect(hiddenRow.className).toContain("opacity-60");
    expect(within(hiddenRow).queryByRole("link", { name: /Móc khóa/ })).toBeNull(); // the page would be a 404
    expect((within(hiddenRow).getByRole("button", { name: "Tăng" }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(hiddenRow).getByRole("button", { name: "Giảm" }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(shortRow).getByRole("button", { name: "Tăng" }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(shortRow).getByRole("button", { name: "Giảm" }) as HTMLButtonElement).disabled).toBe(false); // can be lowered to fit the stock
    expect((within(hiddenRow).getByRole("button", { name: "Xoá" }) as HTMLButtonElement).disabled).toBe(false);

    expect(screen.getByText("2 sản phẩm")).toBeTruthy();                // only the purchasable line
    expect(screen.getByText(/123\.456/)).toBeTruthy();                   // the server's total, not a client sum
    expect(screen.getByRole("alert").textContent).toContain("2 sản phẩm trong giỏ không khả dụng");
    expect(orderButton().disabled).toBe(true);
  });

  it("re-reads the cart after removing a line, which re-enables checkout and refreshes the total", async () => {
    vi.mocked(cartApi.getCart)
      .mockResolvedValueOnce(ok(cart([good, hidden], 200000)))
      .mockResolvedValueOnce(ok(cart([good], 200000)));
    vi.mocked(cartApi.removeCartItem).mockResolvedValue(undefined);
    mount();
    await screen.findByText("Móc khóa đã ẩn");
    expect(orderButton().disabled).toBe(true);

    fireEvent.click(within(document.querySelector('[data-line-state="unsold"]') as HTMLElement).getByRole("button", { name: "Xoá" }));
    await waitFor(() => expect(screen.queryByText("Móc khóa đã ẩn")).toBeNull());
    expect(cartApi.removeCartItem).toHaveBeenCalledWith("l-hidden");
    expect(cartApi.getCart).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("alert")).toBeNull();
    expect(orderButton().disabled).toBe(false);
  });

  it("leaves checkout enabled when every line is available", async () => {
    vi.mocked(cartApi.getCart).mockResolvedValue(ok(cart([good], 200000)));
    mount();
    await screen.findByText("Áo CLB");
    expect(screen.queryByText("Không còn bán")).toBeNull();
    expect(orderButton().disabled).toBe(false);
  });
});
