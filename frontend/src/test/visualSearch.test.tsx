import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
import { VisualSearchModal } from "../components/features/VisualSearchModal";
import { searchMerchByImage } from "../api/merch";

vi.mock("../api/merch", () => ({ searchMerchByImage: vi.fn() }));
const search = vi.mocked(searchMerchByImage);
const file = new File(["image"], "shirt.png", { type: "image/png" });
const result = { success: true, message: "OK", data: { aiDescription: "áo thun, kem, Build with AI", results: [] } };
function mount() { return render(<MemoryRouter><VisualSearchModal open onClose={vi.fn()} /></MemoryRouter>); }
function choose() { fireEvent.change(screen.getByLabelText("Chọn ảnh tìm kiếm"), { target: { files: [file] } }); }

beforeEach(() => {
  search.mockReset();
  vi.stubGlobal("URL", Object.assign(URL, { createObjectURL: vi.fn(() => "blob:preview"), revokeObjectURL: vi.fn() }));
});

describe("visual search recovery", () => {
  it("keeps the selected image and retries after rate limiting", async () => {
    search.mockRejectedValueOnce({ isAxiosError: true, response: { status: 429 } }).mockResolvedValueOnce(result);
    mount(); choose(); fireEvent.click(screen.getByRole("button", { name: "Tìm kiếm bằng AI" }));
    await screen.findByRole("alert");
    expect(screen.getByRole("alert").textContent).toContain("chờ một phút");
    expect(screen.getByAltText("Ảnh cần thử lại").getAttribute("src")).toBe("blob:preview");
    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    await screen.findByText(/AI nhận ra:/);
    expect(search).toHaveBeenCalledTimes(2);
    expect(search.mock.calls[1][0]).toBe(file);
  });

  it("cancels a search and ignores its stale response", async () => {
    let resolve!: (value: typeof result) => void;
    search.mockImplementationOnce(() => new Promise(r => { resolve = r; }));
    mount(); choose(); fireEvent.click(screen.getByRole("button", { name: "Tìm kiếm bằng AI" }));
    expect(screen.getByRole("status").textContent).toContain("Đang phân tích");
    fireEvent.click(screen.getByRole("button", { name: "Hủy tìm kiếm" }));
    expect(search.mock.calls[0][1]?.aborted).toBe(true);
    await act(async () => resolve(result));
    expect(screen.queryByText(/AI nhận ra:/)).toBeNull();
    expect(screen.getByText("Kéo & thả ảnh vào đây")).toBeTruthy();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith("blob:preview");
  });

  it("aborts and releases the preview when closed or unmounted", async () => {
    search.mockImplementation(() => new Promise(() => {}));
    const view = mount(); choose(); fireEvent.click(screen.getByRole("button", { name: "Tìm kiếm bằng AI" }));
    view.unmount();
    expect(search.mock.calls[0][1]?.aborted).toBe(true);
    expect(URL.revokeObjectURL).toHaveBeenCalledWith("blob:preview");
  });

  it("rejects empty images without calling the API", async () => {
    mount();
    fireEvent.change(screen.getByLabelText("Chọn ảnh tìm kiếm"), { target: { files: [new File([], "empty.png", { type: "image/png" })] } });
    await waitFor(() => expect(screen.getByText("Ảnh trống. Vui lòng chọn ảnh khác.")).toBeTruthy());
    expect(search).not.toHaveBeenCalled();
  });
});
