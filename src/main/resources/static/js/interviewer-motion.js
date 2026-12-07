import * as THREE from "./vendor/three-0.160.1.module.js";

const REDUCED_MOTION = "(prefers-reduced-motion: reduce)";

export function mountInterviewerMotion(fighter) {
    const stage = fighter?.querySelector(".interview-cat-stage");
    const canvas = stage?.querySelector("canvas");
    const fallback = stage?.querySelector(".interview-cat-fallback");
    if (!stage || !canvas || !fallback || stage.dataset.mounted) return;
    stage.dataset.mounted = "true";

    let renderer;
    try {
        renderer = new THREE.WebGLRenderer({canvas, alpha: true, antialias: true});
    } catch {
        fallback.textContent = "3D interviewer unavailable";
        return;
    }
    renderer.setClearColor(0x000000, 0);
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.24;

    const scene = new THREE.Scene();
    const camera = new THREE.OrthographicCamera(-2.5, 2.5, 2.5, -2.5, .1, 30);
    camera.position.set(.18, 2.43, 9);
    camera.lookAt(0, 2.05, 0);
    scene.add(new THREE.HemisphereLight(0xe9efff, 0xa06b76, 2.0));
    const key = new THREE.DirectionalLight(0xffe6cb, 2.7);
    key.position.set(-3.5, 6, 5);
    scene.add(key);
    const rim = new THREE.DirectionalLight(0x9cbfff, 2.1);
    rim.position.set(3.5, 4.3, -2);
    scene.add(rim);
    let importedCat;
    let poseImportedCat;
    const shadow = new THREE.Mesh(new THREE.CircleGeometry(1, 48), new THREE.MeshBasicMaterial({
        color: 0x181322, transparent: true, opacity: .26, depthWrite: false
    }));
    shadow.position.set(.1, -.035, 0);
    shadow.rotation.x = -Math.PI / 2;
    shadow.scale.set(1.34, .65, 1);
    scene.add(shadow);

    const media = window.matchMedia(REDUCED_MOTION);
    let visible = false;
    let frame;
    let lastFrame = 0;
    let state = "";
    let stateSince = 0;
    let nextBlink = performance.now() + 1600;

    function draw(now) {
        if (!importedCat) return false;
        const reduced = media.matches;
        const current = fighter.dataset.voiceState;
        if (current !== state) {
            state = current || "ready";
            stateSince = now;
        }
        const time = now / 1000;
        const elapsed = (now - stateSince) / 1000;
        const wordAge = (now - Number(fighter.dataset.voiceBeat || 0)) / 1000;
        const wordPulse = Math.max(0, 1 - wordAge * 4);
        const cadence = (1 + Math.sin(time * 22 + Math.sin(time * 4.3))) / 2;
        const jaw = state === "speaking" ? (reduced ? .26 : .11 + cadence * (.58 + wordPulse * .25)) : 0;
        const blinkTime = (now - nextBlink) / 155;
        const blink = !reduced && blinkTime >= 0 && blinkTime < 1 ? Math.sin(blinkTime * Math.PI) : 0;
        if (blinkTime >= 1) nextBlink = now + 1800 + Math.random() * 2900;

        const confused = fighter.dataset.clarifying === "true";
        const idleYawn = !confused && !reduced && state === "ready" && elapsed >= 30 && elapsed < 31.85;
        const feedback = fighter.dataset.feedback;
        const feedbackElapsed = (now - Number(fighter.dataset.feedbackStart || 0)) / 1000;
        const clap = feedback === "clap" && feedbackElapsed < 1.85;
        const reaction = clap ? "clap" : fighter.dataset.reaction || (idleYawn ? "yawn" : "");
        const longReaction = ["wave", "clap", "thumbs-up", "yawn", "guard"].includes(reaction);
        const reactionAge = clap ? feedbackElapsed / 1.85 : fighter.dataset.reaction
            ? (now - Number(fighter.dataset.reactionStart || 0)) / (longReaction ? 1850 : 800)
            : (elapsed - 30) / 1.85;
        const envelope = age => Math.max(0, Math.sin(Math.PI * Math.min(1, Math.max(0, age))));
        const speechAge = now - Number(fighter.dataset.speechStart ?? -Infinity);
        const speechYawn = !reduced && state === "speaking" && speechAge >= 0 && speechAge < 1100
            ? envelope(speechAge / 1100) : 0;
        const strength = reaction ? (reduced ? .66 : envelope(reactionAge)) : 0;
        const approval = feedback === "approve" ? (reduced ? 1 : Math.min(
            THREE.MathUtils.smoothstep(feedbackElapsed, 0, .32),
            1 - THREE.MathUtils.smoothstep(feedbackElapsed, 1.85, 2.4)
        )) : 0;
        const encouragement = feedback === "encourage" ? (reduced ? .48 : envelope(feedbackElapsed / 1.4)) : 0;
        const motion = {time, elapsed, state, reaction, reactionAge, strength, approval, encouragement, confused, jaw, speechYawn, blink, reduced};
        poseImportedCat(importedCat, motion);
        renderer.render(scene, camera);
        return true;
    }

    function tick(now) {
        frame = undefined;
        if (!visible || media.matches) return;
        if (now - lastFrame >= 30) {
            draw(now);
            lastFrame = now;
        }
        frame = requestAnimationFrame(tick);
    }

    function update() {
        if (frame !== undefined) cancelAnimationFrame(frame);
        frame = undefined;
        if (!visible || !draw(performance.now())) return;
        if (!media.matches) frame = requestAnimationFrame(tick);
    }

    function resize() {
        const width = stage.clientWidth;
        const height = stage.clientHeight;
        if (!width || !height) return;
        const halfHeight = Math.max(2.40, 1.63 * height / width);
        const halfWidth = halfHeight * width / height;
        camera.left = -halfWidth;
        camera.right = halfWidth;
        camera.top = halfHeight;
        camera.bottom = -halfHeight;
        camera.updateProjectionMatrix();
        renderer.setSize(width, height, false);
        if (!draw(performance.now())) return;
        canvas.hidden = false;
        fallback.hidden = true;
    }

    const sizeObserver = new ResizeObserver(resize);
    const visibilityObserver = new IntersectionObserver(([entry]) => {
        visible = entry.isIntersecting;
        update();
    });
    const poseObserver = new MutationObserver(() => {
        if (media.matches) update();
    });
    sizeObserver.observe(stage);
    visibilityObserver.observe(stage);
    poseObserver.observe(fighter, {attributes: true, attributeFilter: ["data-voice-state", "data-reaction", "data-feedback", "data-clarifying"]});
    media.addEventListener("change", update);
    canvas.addEventListener("webglcontextlost", () => {
        visible = false;
        update();
        sizeObserver.disconnect();
        visibilityObserver.disconnect();
        poseObserver.disconnect();
        media.removeEventListener("change", update);
        canvas.hidden = true;
        fallback.textContent = "3D interviewer unavailable";
        fallback.hidden = false;
        stage.dataset.mounted = "unavailable";
    }, {once: true});
    resize();
    import("./happy-m-rig.js?v=thumbs-up").then(async module => {
        const model = await module.loadHappyMRig();
        if (stage.dataset.mounted === "unavailable" || !stage.isConnected) return;
        poseImportedCat = module.poseHappyM;
        importedCat = model;
        scene.add(model.root);
        stage.dataset.catModel = "happy-m";
        resize();
        update();
    }).catch(() => {
        fallback.textContent = "3D interviewer unavailable";
    });
}

if (typeof window !== "undefined") window.mountInterviewerMotion = mountInterviewerMotion;
