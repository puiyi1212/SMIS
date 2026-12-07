import * as THREE from "./vendor/three-0.160.1.module.js";
import {GLTFLoader} from "./vendor/GLTFLoader.js";

const MODEL_URL = new URL("../models/happy-m/scene.gltf", import.meta.url).href;

export async function loadHappyMRig() {
    const asset = await new GLTFLoader().loadAsync(MODEL_URL);
    const model = asset.scene;
    // The export omits metalness, whose glTF default is unsuitable for fur and skin.
    model.traverse(node => {
        if (!node.isMesh) return;
        for (const material of [node.material].flat()) material.metalness = 0;
    });
    const clip = asset.animations[0];
    if (clip) {
        const mixer = new THREE.AnimationMixer(model);
        mixer.clipAction(clip).play();
        mixer.setTime(clip.duration / 2);
    }
    model.updateMatrixWorld(true);

    const bounds = new THREE.Box3().setFromObject(model, true);
    const center = bounds.getCenter(new THREE.Vector3());
    const height = bounds.max.y - bounds.min.y;
    if (!(height > 0)) throw new Error("Happy M has no visible geometry.");

    const keys = new Map();
    model.traverse(node => {
        if (!node.isBone || !node.parent) return;
        const parentRotation = node.parent.getWorldQuaternion(new THREE.Quaternion());
        keys.set(node.name.replace(/_\d+$/, ""), {
            node,
            rotation: node.quaternion.clone(),
            position: node.position.clone(),
            parentRotation,
            inverseParent: parentRotation.clone().invert()
        });
    });

    const root = new THREE.Group();
    const pivot = new THREE.Group();
    root.add(pivot);
    pivot.add(model);
    const scale = 4.18 / height;
    pivot.scale.setScalar(scale);
    pivot.position.set(-center.x * scale, -bounds.min.y * scale, -center.z * scale);
    return {root, keys};
}

function reachWithPaw(rig, side, target, strength, direction, thumbsUp = false) {
    const shoulder = rig.keys.get(`${side}_upArm_00_skn`)?.node;
    const elbow = rig.keys.get(`${side}_lowArm_00_skn`)?.node;
    const wrist = rig.keys.get(`${side}_wrist_00_skn`)?.node;
    const middle = rig.keys.get(`${side}_middle_01_skn`)?.node;
    if (!shoulder || !elbow || !wrist || !middle) return;

    const origin = new THREE.Vector3();
    const from = new THREE.Vector3();
    const to = new THREE.Vector3();
    const parent = new THREE.Quaternion();
    const rotation = new THREE.Quaternion();

    function aim(joint, tip, destination) {
        joint.getWorldPosition(origin);
        tip.getWorldPosition(from).sub(origin).normalize();
        to.copy(destination).sub(origin).normalize();
        rotation.setFromUnitVectors(from, to);
        joint.parent.getWorldQuaternion(parent);
        joint.quaternion.premultiply(rotation.premultiply(parent.clone().invert()).multiply(parent));
        joint.updateWorldMatrix(false, true);
    }

    rig.root.updateMatrixWorld(true);
    const wristTarget = wrist.getWorldPosition(new THREE.Vector3())
        .lerp(rig.root.localToWorld(new THREE.Vector3(...target)), strength);
    for (let pass = 0; pass < 6; pass++) {
        aim(elbow, wrist, wristTarget);
        aim(shoulder, wrist, wristTarget);
    }
    const position = wrist.getWorldPosition(new THREE.Vector3());
    const pointing = new THREE.Vector3(...direction).transformDirection(rig.root.matrixWorld);
    const handTarget = middle.getWorldPosition(new THREE.Vector3()).lerp(position.add(pointing), strength);
    aim(wrist, middle, handTarget);

    if (thumbsUp) {
        const thumb = rig.keys.get(`${side}_thumb_00_skn`)?.node;
        const tip = rig.keys.get(`${side}_thumb_01_skn`)?.node;
        if (thumb && tip) {
            const raised = thumb.getWorldPosition(new THREE.Vector3()).add(new THREE.Vector3(0, 1, 0));
            aim(thumb, tip, tip.getWorldPosition(new THREE.Vector3()).lerp(raised, strength));
        }
    }
}

export function poseHappyM(rig, motion) {
    const {time, state, elapsed, jaw, speechYawn = 0, blink, reaction, reactionAge, strength, encouragement = 0, confused, reduced} = motion;
    const approval = Math.max(motion.approval, reaction === "thumbs-up" ? strength : 0);
    const idle = reduced ? 0 : Math.sin(time * 2.2);
    const listening = state === "listening";
    const listeningLift = listening ? (reduced ? 1 : Math.min(1, elapsed / .24)) : 0;
    const puzzled = confused && !listening ? 1 : 0;
    const thinking = state === "thinking";
    const wave = reaction === "wave" && !listening && !approval ? strength : 0;
    const clap = reaction === "clap" ? strength : 0;
    const clapGap = reduced ? .16 : .085 + .26 * (1 + Math.cos(reactionAge * Math.PI * 6)) / 2;
    const yawn = Math.max(speechYawn, reaction === "yawn" ? strength : 0);
    const recoil = reaction === "poke" ? strength : 0;
    const pet = reaction === "pet" ? strength : 0;
    const tickle = reaction === "tickle" ? strength : 0;
    const guard = reaction === "guard" ? strength : 0;
    const bump = reaction === "glove" ? strength : 0;
    const cheer = reaction === "cheer" ? strength : 0;
    const snack = reaction === "snack" ? strength : 0;
    const nod = state === "complete" && !reduced ? Math.sin(elapsed * 11) * Math.exp(-elapsed * 3) : 0;
    const mouth = Math.max(jaw * (1 - .55 * yawn), yawn * .98, snack * (.5 + idle * .45), tickle * .65, recoil * .28, puzzled * .07);
    const closed = Math.max(blink, yawn * .70, pet * .8, guard * .45);
    const ease = reduced ? 1 : .29;
    const delta = new THREE.Quaternion();
    const angles = new THREE.Euler();
    const position = new THREE.Vector3();

    function turn(name, x, y, z) {
        const key = rig.keys.get(name);
        if (!key) return;
        angles.set(x, y, z);
        delta.setFromEuler(angles).premultiply(key.inverseParent).multiply(key.parentRotation).multiply(key.rotation);
        key.node.quaternion.slerp(delta, ease);
    }
    function move(name, x, y, z) {
        const key = rig.keys.get(name);
        if (!key) return;
        position.set(x, y, z).applyQuaternion(key.inverseParent).add(key.position);
        key.node.position.lerp(position, ease);
    }

    rig.root.position.y = .035 * idle + .08 * cheer - .08 * guard;
    rig.root.rotation.y = -.14;
    turn("c_chest_00_skn", .035 * idle + guard * .09, thinking ? .11 : 0, -.12 * recoil + .06 * idle);
    turn("c_head_00_skn",
        (listening ? -.1 : 0) - .24 * yawn + .14 * nod + .23 * encouragement + .08 * puzzled,
        thinking ? .20 : listening ? -.18 : .16 * puzzled,
        .15 * listeningLift + .18 * pet + .13 * wave - .19 * recoil - .24 * puzzled);
    turn("c_jaw_skn", mouth * .32, 0, 0);
    move("c_lowTeeth_skn", 0, -mouth * 4.0, -.42 * mouth);
    move("c_toungeMain_skn", 0, -mouth * 2.6, mouth * .5);
    for (let index = 0; index < 6; index++) {
        turn(`c_tail_0${index}_skn`, 0, reduced ? 0 : Math.sin(time * 2.7 - index * .5) * .13, cheer * .075);
    }

    for (const [index, side] of ["l", "r"].entries()) {
        const sign = index ? -1 : 1;
        const listeningPaw = side === "r" ? listeningLift : 0;
        const gesturePaw = index === 0 ? Math.max(approval, wave) : 0;
        const greetingSweep = wave && !reduced ? Math.sin(time * 13) * wave : 0;
        const talk = state === "speaking" && !reduced ? .065 * Math.sin(time * 5 + index) : 0;
        move(`${side}_clavicle_00_skn`, -sign * clap * 1.5,
            14 * listeningPaw + 11 * gesturePaw + 3 * clap, 2.5 * clap);
        turn(`${side}_upArm_00_skn`, -.65 + talk - .18 * guard,
            -sign * (.24 * guard + .18 * bump),
            sign * (-.10 + 1.1 * yawn + 1.45 * cheer + .57 * guard));
        turn(`${side}_lowArm_00_skn`, -.18 + talk, -sign * (.19 + .36 * guard + .28 * bump),
            sign * (.09 + .54 * guard));
        turn(`${side}_wrist_00_skn`, 0, 0, 0);
        turn(`${side}_thumb_00_skn`, 0, 0, 0);
        if (index === 0) {
            for (const finger of ["index", "middle", "pinky"]) {
                turn(`l_${finger}_01_skn`, -.28 * approval, 0, -.86 * approval);
            }
        }
        if (clap) {
            reachWithPaw(rig, side, [sign * clapGap, 2.36, .27], clap, [-sign * .3, .56, .06]);
        } else if (gesturePaw) {
            const target = wave ? [.92 + greetingSweep * .19, 3.19, .04] : [.76, 2.9, .31];
            const direction = wave ? [greetingSweep * .42, 1, .08] : [.26, -.28, .96];
            reachWithPaw(rig, side, target, gesturePaw, direction, !wave);
        } else if (listeningPaw) {
            reachWithPaw(rig, side, [-.83, 3.23, -.09], listeningPaw, [.21, 1, -.12]);
        }
        turn(`${side}_eyeAim_skn`, thinking ? -.11 : -.055 * puzzled, thinking ? .15 : listening ? -.08 : -.14 * puzzled, 0);
        turn(`${side}_ear_skn`, -.20 * guard + .10 * listeningPaw, 0, sign * (.16 * recoil - .17 * pet + (index ? -.18 : .08) * puzzled));
        move(`${side}_browIn_skn`, 0, 1.2 * listeningLift + 2.0 * wave - 2.1 * guard - .7 * yawn + (index ? -1.4 : 3.8) * puzzled, 0);
        move(`${side}_browMid_skn`, 0, 1.1 * listeningLift + 1.8 * wave - 1.2 * guard - .7 * yawn + (index ? -1.25 : 3.1) * puzzled, 0);
        move(`${side}_mouthLowLips_skn`, 0, -mouth * 3.8, 0);
        move(`${side}_mouthCorner_skn`, 0, -mouth * 1.3 + approval * 1.5 - guard * .9 - (index ? 2.9 : 1.8) * puzzled, 0);
        for (const part of ["In", "Out"]) {
            move(`${side}_eyelidUp${part}_skn`, 0, -closed * 5.2, 0);
            move(`${side}_eyelidDwn${part}_skn`, 0, closed * 1.4, 0);
        }
    }
}
