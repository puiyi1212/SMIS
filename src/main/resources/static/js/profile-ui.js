
const avatarMenuButton = document.getElementById("avatarMenuButton");
const avatarMenu = document.getElementById("avatarMenu");
const pictureInput = document.getElementById("pictureInput");
const profilePicture = document.getElementById("profilePicture");
const avatarInitial = document.getElementById("avatarInitial");
const removePicture = document.getElementById("removePicture");

let currentImageUrl = null;

// Display saved profile picture
async function loadProfilePicture() {
    try {
        const response = await fetch("/api/profile/picture");

        if (!response.ok) {
            showDefaultPicture();
            return;
        }

        const imageBlob = await response.blob();

        if (currentImageUrl) {
            URL.revokeObjectURL(currentImageUrl);
        }

        currentImageUrl = URL.createObjectURL(imageBlob);

        profilePicture.style.backgroundImage =
            `url("${currentImageUrl}")`;

        avatarInitial.style.display = "none";

    } catch (error) {
        console.error("Failed to load profile picture:", error);
    }
}

// Show default initial
function showDefaultPicture() {
    profilePicture.style.backgroundImage = "none";
    avatarInitial.style.display = "block";

    if (currentImageUrl) {
        URL.revokeObjectURL(currentImageUrl);
        currentImageUrl = null;
    }
}

// Open and close picture menu
avatarMenuButton.addEventListener("click", () => {
    avatarMenu.hidden = !avatarMenu.hidden;
});

// Select and upload picture
pictureInput.addEventListener("change", async () => {
    const file = pictureInput.files[0];

    if (!file) return;

    if (!file.type.startsWith("image/")) {
        alert("Please select an image.");
        pictureInput.value = "";
        return;
    }

    if (file.size > 5 * 1024 * 1024) {
        alert("Image must be smaller than 5MB.");
        pictureInput.value = "";
        return;
    }

    const formData = new FormData();
    formData.append("picture", file);

    try {
        const response = await fetch("/api/profile/picture", {
            method: "POST",
            body: formData
        });

        const result = await response.json();

        if (result.success) {
            alert("Profile picture uploaded successfully.");
            await loadProfilePicture();
        } else {
            alert(result.message);
        }

    } catch (error) {
        alert("Failed to upload picture.");
        console.error(error);
    }

    pictureInput.value = "";
    avatarMenu.hidden = true;
});

// Delete saved profile picture
removePicture.addEventListener("click", async () => {
    try {
        const response = await fetch("/api/profile/picture", {
            method: "DELETE"
        });

        const result = await response.json();

        if (result.success) {
            showDefaultPicture();
            alert("Profile picture removed.");
        } else {
            alert(result.message);
        }

    } catch (error) {
        alert("Failed to remove picture.");
        console.error(error);
    }

    avatarMenu.hidden = true;
});

// Load saved picture when page opens
loadProfilePicture();

// Delete user account
const deleteAccountButton = document.getElementById("deleteAccount");

deleteAccountButton.addEventListener("click", async () => {
    const confirmed = confirm(
        "Are you sure you want to delete your account? This action cannot be undone."
    );

    if (!confirmed) return;

    try {
        const response = await fetch("/api/profile", {
            method: "DELETE"
        });

        const result = await response.json();

        if (result.success) {
            alert("Your account has been deleted successfully.");
            window.location.href = "index.html";
        } else {
            alert(result.message);
        }

    } catch (error) {
        alert("Failed to delete account.");
        console.error(error);
    }
});
