(() => {
    const cover = document.getElementById("profileCover");
    const coverImage = document.getElementById("profileCoverImage");
    const editCover = document.getElementById("editCover");
    const coverMenu = document.getElementById("coverMenu");
    const uploadCover = document.getElementById("uploadCover");
    const removeCover = document.getElementById("removeCover");
    const coverInput = document.getElementById("coverInput");
    const coverStatus = document.getElementById("coverStatus");
    const removeDialog = document.getElementById("removeCoverDialog");

    const defaultCover = coverImage.getAttribute("src");
    const coverTypes = ["image/jpeg", "image/png", "image/webp"];
    let uploadedCoverUrl;

    function showStatus(message = "", state = "") {
        coverStatus.textContent = message;
        coverStatus.dataset.state = state;
    }

    function renderCover(mode, image) {
        if (uploadedCoverUrl) URL.revokeObjectURL(uploadedCoverUrl);
        uploadedCoverUrl = image ? URL.createObjectURL(image) : null;
        const empty = mode === "empty";
        cover.classList.toggle("profile-cover--empty", empty);
        coverImage.hidden = empty;
        if (empty) {
            coverImage.removeAttribute("src");
        } else {
            coverImage.src = uploadedCoverUrl || defaultCover;
        }
        removeCover.hidden = empty;
    }

    async function loadCover() {
        const response = await fetch("/api/profile/cover", {cache: "no-store"});
        if (response.status === 401) {
            window.location.replace("index.html");
            return;
        }
        if (response.status === 404) {
            renderCover("default");
        } else if (response.status === 204) {
            renderCover("empty");
        } else if (response.ok) {
            renderCover("uploaded", await response.blob());
        } else {
            throw new Error("Could not load the cover.");
        }
    }

    async function updateCover(options) {
        editCover.disabled = true;
        showStatus();
        try {
            const result = await apiRequest("/profile/cover", options);
            if (!result.success) {
                showStatus(result.message, "error");
                return;
            }

            try {
                await loadCover();
                showStatus(result.message);
            } catch {
                showStatus("Cover saved. Refresh to see the change.", "error");
            }
        } catch {
            showStatus("Could not update the cover. Try again.", "error");
        } finally {
            editCover.disabled = false;
            if (document.activeElement === document.body) editCover.focus();
        }
    }

    editCover.addEventListener("click", () => {
        const bounds = editCover.getBoundingClientRect();
        coverMenu.style.top = bounds.bottom + 5 + "px";
        coverMenu.style.right = window.innerWidth - bounds.right + "px";
    });

    uploadCover.addEventListener("click", () => {
        coverMenu.hidePopover();
        coverInput.click();
    });

    coverInput.addEventListener("change", async () => {
        const file = coverInput.files[0];
        coverInput.value = "";
        if (!file) return;
        if (!coverTypes.includes(file.type) || file.size === 0 || file.size > 5 * 1024 * 1024) {
            showStatus("Choose a JPEG, PNG, or WebP image up to 5 MB.", "error");
            return;
        }

        editCover.disabled = true;
        try {
            const image = await createImageBitmap(file);
            image.close();
        } catch {
            editCover.disabled = false;
            editCover.focus();
            showStatus("Could not open that image. Choose another file.", "error");
            return;
        }

        const body = new FormData();
        body.append("cover", file);
        await updateCover({method: "POST", headers: {}, body});
    });

    removeCover.addEventListener("click", () => {
        coverMenu.hidePopover();
        removeDialog.returnValue = "";
        removeDialog.showModal();
    });

    removeDialog.addEventListener("close", () => {
        if (removeDialog.returnValue === "remove") {
            updateCover({method: "DELETE"});
        } else {
            editCover.focus();
        }
    });

    loadCover()
        .catch(() => showStatus("Could not load the cover. Refresh to try again.", "error"))
        .finally(() => { editCover.disabled = false; });
})();
