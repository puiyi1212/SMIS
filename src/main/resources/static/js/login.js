const guideLink = document.getElementById("howItWorksLink");
const guideSection = document.getElementById("how-it-works");
const guideHash = "#how-it-works";

function clearGuideHash() {
    if (window.location.hash === guideHash) {
        window.history.replaceState(window.history.state, "", window.location.pathname + window.location.search);
    }
}

guideLink.addEventListener("click", event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    clearGuideHash();
    guideSection.focus({preventScroll: true});
    guideSection.scrollIntoView({block: "start"});
});

const navigation = window.performance.getEntriesByType("navigation")[0];
if (navigation?.type === "reload" && (!window.location.hash || window.location.hash === guideHash)) {
    const previousRestoration = window.history.scrollRestoration;
    window.history.scrollRestoration = "manual";
    clearGuideHash();
    window.addEventListener("pageshow", () => {
        window.requestAnimationFrame(() => {
            window.scrollTo(0, 0);
            window.history.scrollRestoration = previousRestoration;
        });
    }, {once: true});
}
