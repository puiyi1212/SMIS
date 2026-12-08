(() => {
    const profileName = document.getElementById("profileName");
    const profileBio = document.getElementById("profileBio");
    const speechCount = document.getElementById("profileSpeechCount");
    const interviewCount = document.getElementById("profileInterviewCount");
    const speechGoal = document.getElementById("profileSpeechGoal");
    const speechGoalCount = document.getElementById("profileSpeechGoalCount");
    const interviewGoal = document.getElementById("profileInterviewGoal");
    const interviewGoalCount = document.getElementById("profileInterviewGoalCount");
    const statsMessage = document.getElementById("profileStatsMessage");
    const practiceCountFormat = new Intl.NumberFormat();

    const profileSummary = document.getElementById("profileSummary");
    const profileFullName = document.getElementById("profileFullName");
    const profileStudentId = document.getElementById("profileStudentId");
    const profileEmail = document.getElementById("profileEmail");
    const profileForm = document.getElementById("profileForm");
    const studentId = document.getElementById("studentId");
    const studentName = document.getElementById("studentName");
    const studentEmail = document.getElementById("studentEmail");
    const studentBio = document.getElementById("studentBio");
    const editButton = document.getElementById("editButton");
    const saveButton = document.getElementById("saveButton");
    const cancelButton = document.getElementById("cancelButton");
    const profileMessage = document.getElementById("profileMessage");

    const profilePicture = document.getElementById("profilePicture");
    const profilePhotoInitial = document.getElementById("profilePhotoInitial");
    const pictureInput = document.getElementById("pictureInput");
    const editPicture = document.getElementById("editPicture");
    const pictureMenu = document.getElementById("pictureMenu");
    const changePicture = document.getElementById("changePicture");
    const removePicture = document.getElementById("removePicture");
    const pictureMessage = document.getElementById("pictureMessage");

    const deleteAccount = document.getElementById("deleteAccount");
    const deleteDialog = document.getElementById("deleteAccountDialog");
    const deleteForm = document.getElementById("deleteAccountForm");
    const deleteMessage = document.getElementById("deleteAccountMessage");
    const cancelDeletion = document.getElementById("cancelAccountDeletion");
    const confirmDeletion = document.getElementById("confirmAccountDeletion");
    const passwordForm = document.getElementById("passwordForm");
    const currentPassword = document.getElementById("currentPassword");
    const newPassword = document.getElementById("newPassword");
    const confirmNewPassword = document.getElementById("confirmNewPassword");
    const passwordSubmit = document.getElementById("passwordSubmit");
    const passwordMessage = document.getElementById("passwordMessage");

    let savedProfile;
    let photoUrl;

    function showMessage(element, text = "", state = "") {
        element.textContent = text;
        element.dataset.state = state;
    }

    function renderProfile(profile) {
        savedProfile = profile;
        profileName.textContent = profile.name;
        profilePhotoInitial.textContent = profileInitial(profile.name);
        profilePhotoInitial.hidden = Boolean(photoUrl);
        profileFullName.textContent = studentName.value = profile.name;
        profileStudentId.textContent = studentId.value = profile.studentId;
        profileEmail.textContent = studentEmail.value = profile.email;
        const bio = profile.bio?.trim() ?? "";
        studentBio.value = profileBio.textContent = bio;
        profileBio.hidden = !bio;
    }

    function setEditing(editing) {
        profileSummary.hidden = editing;
        profileForm.hidden = !editing;
        editButton.disabled = editing;
        editButton.setAttribute("aria-expanded", String(editing));
        (editing ? studentName : editButton).focus();
    }

    editButton.addEventListener("click", () => {
        showMessage(profileMessage);
        setEditing(true);
    });

    cancelButton.addEventListener("click", () => {
        renderProfile(savedProfile);
        showMessage(profileMessage);
        setEditing(false);
    });

    profileForm.addEventListener("submit", async event => {
        event.preventDefault();
        if (profileForm.hidden || saveButton.disabled) return;
        const name = studentName.value.trim();
        const email = studentEmail.value.trim();
        const bio = studentBio.value.trim();
        if (!name || !email) {
            showMessage(profileMessage, "Enter your full name and email address.", "error");
            (name ? studentEmail : studentName).focus();
            return;
        }

        saveButton.disabled = cancelButton.disabled = true;
        studentName.readOnly = studentEmail.readOnly = studentBio.readOnly = true;
        showMessage(profileMessage, "Saving…");
        try {
            const result = await apiRequest("/profile", {method: "PUT", body: JSON.stringify({name, email, bio})});
            if (!result.success) {
                showMessage(profileMessage, result.message, "error");
                return;
            }
            renderProfile(result.data);
            setEditing(false);
            showMessage(profileMessage, "Profile saved.");
        } catch {
            showMessage(profileMessage, "Could not save your profile. Try again.", "error");
        } finally {
            saveButton.disabled = cancelButton.disabled = false;
            studentName.readOnly = studentEmail.readOnly = studentBio.readOnly = false;
        }
    });

    function renderPhoto(blob) {
        if (photoUrl) URL.revokeObjectURL(photoUrl);
        photoUrl = blob ? URL.createObjectURL(blob) : null;
        if (photoUrl) {
            profilePicture.src = photoUrl;
        } else {
            profilePicture.removeAttribute("src");
        }
        profilePicture.hidden = !photoUrl;
        profilePhotoInitial.hidden = Boolean(photoUrl);
        removePicture.hidden = !photoUrl;
    }

    async function loadPhoto() {
        renderPhoto(await fetchProfilePicture());
    }

    async function updatePhoto(options, successMessage, errorMessage) {
        editPicture.disabled = true;
        showMessage(pictureMessage);
        try {
            const result = await apiRequest("/profile/picture", options);
            if (!result.success) {
                showMessage(pictureMessage, result.message, "error");
                return;
            }
            try {
                await loadPhoto();
                showMessage(pictureMessage, successMessage);
            } catch {
                showMessage(pictureMessage, "Photo updated. Refresh to see the change.", "error");
            }
        } catch {
            showMessage(pictureMessage, errorMessage, "error");
        } finally {
            editPicture.disabled = false;
            if (document.activeElement === document.body) editPicture.focus();
        }
    }

    editPicture.addEventListener("click", () => {
        const bounds = editPicture.getBoundingClientRect();
        const fitsBelow = window.innerHeight - bounds.bottom >= 100;
        pictureMenu.style.right = Math.max(8, window.innerWidth - bounds.right) + "px";
        pictureMenu.style.top = fitsBelow ? bounds.bottom + 5 + "px" : "auto";
        pictureMenu.style.bottom = fitsBelow ? "auto" : window.innerHeight - bounds.top + 5 + "px";
    });

    changePicture.addEventListener("click", () => {
        pictureMenu.hidePopover();
        pictureInput.click();
    });
    pictureInput.addEventListener("change", () => {
        const file = pictureInput.files[0];
        pictureInput.value = "";
        if (!file) return;
        if (!file.type.startsWith("image/") || file.size === 0 || file.size > 5 * 1024 * 1024) {
            showMessage(pictureMessage, "Choose an image up to 5 MB.", "error");
            return;
        }

        const body = new FormData();
        body.append("picture", file);
        updatePhoto({method: "POST", headers: {}, body}, "Photo updated.", "Could not upload your photo. Try again.");
    });
    removePicture.addEventListener("click", () => {
        pictureMenu.hidePopover();
        updatePhoto({method: "DELETE"}, "Photo removed.", "Could not remove your photo. Try again.");
    });

    deleteAccount.addEventListener("click", () => {
        showMessage(deleteMessage);
        deleteDialog.showModal();
    });
    cancelDeletion.addEventListener("click", () => deleteDialog.close());
    deleteDialog.addEventListener("cancel", event => {
        if (confirmDeletion.disabled) event.preventDefault();
    });

    deleteForm.addEventListener("submit", async event => {
        event.preventDefault();
        if (confirmDeletion.disabled) return;
        confirmDeletion.disabled = cancelDeletion.disabled = true;
        showMessage(deleteMessage, "Deleting account…");
        try {
            const result = await apiRequest("/profile", {method: "DELETE"});
            if (result.success) {
                window.location.replace("index.html");
                return;
            }
            showMessage(deleteMessage, result.message, "error");
        } catch {
            showMessage(deleteMessage, "Could not delete your account. Try again.", "error");
        }
        confirmDeletion.disabled = cancelDeletion.disabled = false;
        confirmDeletion.focus();
    });

    for (const toggle of passwordForm.querySelectorAll(".profile-password-toggle")) {
        const input = document.getElementById(toggle.getAttribute("aria-controls"));
        const label = toggle.dataset.passwordLabel;

        function setPasswordVisible(visible) {
            input.type = visible ? "text" : "password";
            toggle.toggleAttribute("data-visible", visible);
            toggle.setAttribute("aria-label", `${visible ? "Hide" : "Show"} ${label}`);
        }

        toggle.addEventListener("click", () => setPasswordVisible(input.type === "password"));
        passwordForm.addEventListener("reset", () => setPasswordVisible(false));
    }

    passwordForm.addEventListener("submit", async event => {
        event.preventDefault();
        if (passwordSubmit.disabled) return;
        if (!newPassword.value || newPassword.value.length < 6) {
            showMessage(passwordMessage, "New password must contain at least 6 characters.", "error");
            newPassword.focus();
            return;
        }
        if (newPassword.value !== confirmNewPassword.value) {
            showMessage(passwordMessage, "The new password and confirmation do not match.", "error");
            confirmNewPassword.focus();
            return;
        }
        passwordSubmit.disabled = true;
        showMessage(passwordMessage, "Updating password…");
        try {
            const result = await apiRequest("/profile/password", {
                method: "PUT",
                body: JSON.stringify({
                    currentPassword: currentPassword.value,
                    newPassword: newPassword.value,
                    confirmPassword: confirmNewPassword.value
                })
            });
            if (!result.success) {
                showMessage(passwordMessage, result.message, "error");
                return;
            }
            passwordForm.reset();
            showMessage(passwordMessage, result.message);
        } catch {
            showMessage(passwordMessage, "Could not update your password. Try again.", "error");
        } finally {
            passwordSubmit.disabled = false;
        }
    });

    function renderGoal(progress, label, count) {
        progress.value = Math.min(count, progress.max);
        label.textContent = progress.value + " / " + progress.max;
    }

    async function loadPracticeStats() {
        try {
            const result = await apiRequest("/dashboard");
            if (result.success) {
                const {speechPractices, totalInterviews} = result.data;
                speechCount.textContent = practiceCountFormat.format(speechPractices);
                interviewCount.textContent = practiceCountFormat.format(totalInterviews);
                renderGoal(speechGoal, speechGoalCount, speechPractices);
                renderGoal(interviewGoal, interviewGoalCount, totalInterviews);
                return;
            }
        } catch {
            // The profile remains usable when the stats request fails.
        }
        speechGoal.hidden = interviewGoal.hidden = true;
        showMessage(statsMessage, "Could not load practice counts.", "error");
    }

    async function loadProfile() {
        try {
            const result = await apiRequest("/profile");
            if (!result.success) {
                showMessage(profileMessage, result.message, "error");
                return;
            }
            renderProfile(result.data);
            showMessage(profileMessage);
            editButton.disabled = deleteAccount.disabled = false;
            loadPracticeStats();
        } catch {
            showMessage(profileMessage, "Could not load your profile. Refresh to try again.", "error");
            return;
        }
        try {
            await loadPhoto();
        } catch {
            showMessage(pictureMessage, "Could not load your photo. Refresh to try again.", "error");
        } finally {
            editPicture.disabled = false;
        }
    }

    loadProfile();
})();
