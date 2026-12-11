(function () {
    const canvas = document.getElementById('samuraiArenaCanvas');
    const container = document.getElementById('samuraiArena');
    if (!canvas || !container) return;

    const status = document.getElementById('samuraiSceneStatus');
    const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const modelUrls = {
        'samurai-warrior': '/models/samurai/samurai-warrior.glb',
        ronin: '/models/samurai/ronin.glb'
    };
    const boneProfiles = {
        'samurai-warrior': {
            hips: 'Hips', spine: 'Spine', chest: 'Chest', neck: 'Neck', head: 'Head',
            shoulderL: 'UpperArm_L', elbowL: 'LowerArm_L', handL: 'Hand_L',
            shoulderR: 'UpperArm_R', elbowR: 'LowerArm_R', handR: 'Hand_R',
            thighL: 'UpperLeg_L', kneeL: 'LowerLeg_L', footL: 'Foot_L',
            thighR: 'UpperLeg_R', kneeR: 'LowerLeg_R', footR: 'Foot_R',
            weaponSocket: 'Hand_R', sheathSocket: 'Hips',
            weaponOffset: [0, .015, .015], weaponRotation: [0, 0, 0]
        },
        ronin: {
            hips: 'Hips', spine: 'Spine', chest: 'Chest', neck: 'Neck', head: 'Head',
            shoulderL: 'UpperArm_L', elbowL: 'LowerArm_L', handL: 'Hand_L',
            shoulderR: 'UpperArm_R', elbowR: 'LowerArm_R', handR: 'Hand_R',
            thighL: 'UpperLeg_L', kneeL: 'LowerLeg_L', footL: 'Foot_L',
            thighR: 'UpperLeg_R', kneeR: 'LowerLeg_R', footR: 'Foot_R',
            weaponSocket: 'Hand_R', sheathSocket: 'Hips',
            weaponOffset: [0, .01, .025], weaponRotation: [0, .04, 0]
        }
    };
    const attackMoves = ['QuickSlash', 'HeavySlash', 'ThrustAttack', 'ComboAttack'];
    const strikeProfiles = {
        quickslash: { duration: .86, impact: .4, forward: .14, hit: 'LightHit' },
        heavyslash: { duration: 1.28, impact: .68, forward: .23, hit: 'HeavyHit', heavy: true },
        thrustattack: { duration: .92, impact: .43, forward: .28, hit: 'HeavyHit', heavy: true },
        comboattack: { duration: 1.98, impact: 1.36, forward: .2, hit: 'HeavyHit', heavy: true },
        drawslash: { duration: 1.16, impact: .58, forward: .13, hit: 'LightHit' },
        counterattack: {
            duration: 1.12, clash: .34, impact: .58, forward: .18,
            hit: 'Stagger', heavy: true
        },
        specialattack: { duration: 1.5, impact: .58, forward: .26, hit: 'Knockback', heavy: true }
    };
    const actionAliases = {
        attack: 'QuickSlash', quickattack: 'QuickSlash', quickslash: 'QuickSlash',
        heavyattack: 'HeavySlash', heavyslash: 'HeavySlash',
        thrust: 'ThrustAttack', thrustattack: 'ThrustAttack',
        combo: 'ComboAttack', comboattack: 'ComboAttack',
        draw: 'DrawSlash', drawslash: 'DrawSlash', drawweapon: 'DrawWeapon',
        counter: 'CounterAttack', counterattack: 'CounterAttack',
        special: 'SpecialAttack', specialattack: 'SpecialAttack',
        defend: 'SwordBlock', block: 'SwordBlock', swordblock: 'SwordBlock',
        highguard: 'HighGuard', lowguard: 'LowGuard', parry: 'Parry',
        dodgeleft: 'DodgeLeft', dodgeright: 'DodgeRight', backstep: 'Backstep',
        hit: 'LightHit', lighthit: 'LightHit', heavyhit: 'HeavyHit',
        stagger: 'Stagger', knockback: 'Knockback', recover: 'Recover',
        victory: 'VictoryPose', victorypose: 'VictoryPose',
        defeat: 'DefeatPose', defeatpose: 'DefeatPose'
    };
    const state = {
        battleMode: 'PVP',
        playerCharacter: 'samurai-warrior',
        opponentCharacter: 'ronin',
        arena: 'temple',
        quality: 'medium',
        ready: false,
        loading: null,
        THREE: null,
        scene: null,
        camera: null,
        renderer: null,
        sunlight: null,
        clock: null,
        environment: null,
        actors: {},
        models: {},
        animationFrame: 0,
        resizeObserver: null,
        visibilityObserver: null,
        visible: true,
        disposed: false,
        introStartedAt: 0,
        combatEvents: [],
        attackSequenceIndex: 0,
        impactEffect: null,
        cameraShake: null,
        cameraBasePosition: null,
        queuedEvents: [],
        eventIds: new Set(),
        flags: [],
        petals: null,
        sparks: null,
        slash: null
    };

    function setStatus(message) {
        if (status) status.textContent = message;
    }

    function queueEvent(event) {
        state.queuedEvents.push(event);
        if (state.queuedEvents.length > 12) state.queuedEvents.shift();
    }

    const api = {
        setBattleMode(mode) {
            const nextMode = mode === 'AI' ? 'AI' : 'PVP';
            if (state.battleMode === nextMode && (state.ready || state.loading)) return;
            state.battleMode = nextMode;
            container.dataset.battleMode = state.battleMode.toLowerCase();
            void initialize();
        },
        setCharacters(playerCharacter, opponentCharacter) {
            let changed = false;
            if (modelUrls[playerCharacter] && state.playerCharacter !== playerCharacter) {
                state.playerCharacter = playerCharacter;
                changed = true;
            }
            if (modelUrls[opponentCharacter] && state.opponentCharacter !== opponentCharacter) {
                state.opponentCharacter = opponentCharacter;
                changed = true;
            }
            if (changed && state.ready) {
                rebuildActors();
                beginIntro();
            }
        },
        setArena(arena) {
            if (!['temple', 'sakura', 'bamboo', 'castle', 'cyberpunk'].includes(arena)) return;
            if (state.arena === arena) return;
            state.arena = arena;
            if (state.ready) buildEnvironment();
        },
        setQuality(quality) {
            if (!['low', 'medium', 'high'].includes(quality)) return;
            if (state.quality === quality) return;
            state.quality = quality;
            applyQuality();
        },
        attack(side, move, eventId) {
            if (!rememberEventId(eventId)) return;
            const value = String(side || '').toUpperCase();
            const event = {
                type: 'attack',
                side: ['PLAYER', 'OPPONENT', 'BOTH'].includes(value) ? value : 'OPPONENT',
                move
            };
            if (state.ready) handleEvent(event);
            else queueEvent(event);
        },
        playAnimation(actor, animation, eventId) {
            if (!rememberEventId(eventId)) return;
            const event = { type: 'animation', actor, animation };
            if (state.ready) handleEvent(event);
            else queueEvent(event);
        },
        playCombatSequence(sequence, side, eventId) {
            if (!rememberEventId(eventId)) return;
            const event = { type: 'sequence', sequence, side };
            if (state.ready) handleEvent(event);
            else queueEvent(event);
        },
        setResult(outcome) {
            const event = { type: 'result', outcome };
            if (state.ready) handleEvent(event);
            else queueEvent(event);
        },
        getDiagnostics() {
            const actors = {};
            Object.entries(state.actors).forEach(([side, actor]) => {
                actor.model.updateMatrixWorld(true);
                const bonePose = {};
                ['hips', 'spine', 'chest', 'shoulderR', 'elbowR', 'handR',
                    'shoulderL', 'elbowL'].forEach(key => {
                    const bone = actor.model.getObjectByName(actor.profile[key]);
                    if (!bone) return;
                    const rest = bone.userData.jepsRestQuaternion || bone.quaternion;
                    const offset = rest.clone().invert().multiply(bone.quaternion);
                    const euler = new state.THREE.Euler().setFromQuaternion(offset, 'XYZ');
                    bonePose[key] = [euler.x, euler.y, euler.z].map(value =>
                        Number(value.toFixed(2)));
                });
                const handPosition = actor.model.getObjectByName(actor.profile.weaponSocket)
                    .getWorldPosition(new state.THREE.Vector3());
                const weaponPosition = actor.weapon.sword.getWorldPosition(new state.THREE.Vector3());
                const weaponTipPosition = actor.weapon.tip.getWorldPosition(new state.THREE.Vector3());
                actors[side] = {
                    model: actor.modelId,
                    skinnedMeshes: actor.skinnedMeshes,
                    bones: actor.animation.boneCount,
                    nativeClips: actor.animation.nativeNames,
                    customClips: actor.animation.customNames,
                    combatRigValid: actor.animation.combatRigValid,
                    currentAnimation: actor.animation.currentState,
                    weaponAttached: Boolean(actor.weapon && actor.weapon.attached),
                    weaponSocket: actor.weapon ? actor.weapon.socketName : null,
                    weaponMeshes: actor.weapon ? actor.weapon.meshCount : 0,
                    weaponVisible: Boolean(actor.weapon && actor.weapon.sword.visible),
                    weaponTrailVisible: Boolean(actor.weapon && actor.weapon.trail.visible),
                    handPosition: handPosition.toArray().map(value => Number(value.toFixed(2))),
                    weaponPosition: weaponPosition.toArray().map(value => Number(value.toFixed(2))),
                    weaponTipPosition: weaponTipPosition.toArray().map(value => Number(value.toFixed(2))),
                    rootPosition: actor.root.position.toArray().map(value => Number(value.toFixed(2))),
                    actionWeight: actor.animation.activeAction
                        ? Number(actor.animation.activeAction.getEffectiveWeight().toFixed(2)) : 0,
                    introActive: Boolean(actor.introStartedAt),
                    bonePose,
                    strikePhase: actor.animation.getStrikePhase()
                };
            });
            return {
                ready: state.ready,
                visible: state.visible,
                documentHidden: document.hidden,
                frameScheduled: Boolean(state.animationFrame),
                engine: state.THREE ? 'Three.js r' + state.THREE.REVISION : null,
                arena: state.arena,
                quality: state.quality,
                effects: {
                    slashVisible: Boolean(state.slash && state.slash.visible),
                    sparksOpacity: state.sparks ? state.sparks.points.material.opacity : 0,
                    activeStrikes: state.combatEvents.length,
                    cameraShake: Boolean(state.cameraShake)
                },
                actors
            };
        },
        dispose() {
            state.disposed = true;
            if (state.animationFrame) cancelAnimationFrame(state.animationFrame);
            if (state.resizeObserver) state.resizeObserver.disconnect();
            if (state.visibilityObserver) state.visibilityObserver.disconnect();
            Object.values(state.actors).forEach(actor => actor.weapon.dispose());
            if (state.renderer) state.renderer.dispose();
        }
    };
    window.JepsSamuraiScene = api;

    function rememberEventId(value) {
        const key = String(value || '');
        if (!key) return true;
        if (state.eventIds.has(key)) return false;
        state.eventIds.add(key);
        if (state.eventIds.size > 200) state.eventIds.delete(state.eventIds.values().next().value);
        return true;
    }

    function normalizeName(value) {
        return String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '');
    }

    class CharacterAnimationController {
        constructor(THREE, root, clips, profile, weapon) {
            this.THREE = THREE;
            this.root = root;
            this.profile = profile;
            this.weapon = weapon;
            this.mixer = new THREE.AnimationMixer(root);
            this.nativeClips = new Map(clips.map(clip => [normalizeName(clip.name), clip]));
            this.nativeNames = clips.map(clip => clip.name);
            this.bones = new Map();
            root.traverse(object => {
                if (object.isBone) this.bones.set(object.name, object);
            });
            this.boneCount = this.bones.size;
            this.customClips = new Map();
            this.aliases = {
                attack: 'quickslash',
                defend: 'swordblock',
                hit: 'lighthit',
                victory: 'victorypose',
                defeat: 'defeatpose',
                quickattack: 'quickslash',
                heavyattack: 'heavyslash',
                thrust: 'thrustattack',
                combo: 'comboattack',
                drawslash: 'drawslash',
                special: 'specialattack',
                counter: 'counterattack',
                block: 'swordblock',
                dodge: 'dodgeleft',
                stagger: 'stagger',
                knockback: 'knockback',
                recover: 'recover'
            };
            this.activeAction = null;
            this.currentState = 'Idle';
            this.elapsed = 0;
            this.currentDuration = 0;
            this.createCombatClips();
            this.customNames = Array.from(this.customClips.values(), clip => clip.name
                .replace('JEPS_', '').replace(/([A-Z])/g, ' $1').trim());
            this.combatRigValid = Object.values(profile).filter(value => typeof value === 'string')
                .every(name => this.bones.has(name));
            if (!this.combatRigValid || this.customClips.size < 20) {
                throw new Error('Character rig cannot support the complete combat animation set.');
            }
            this.mixer.addEventListener('finished', event => {
                if (event.action !== this.activeAction) return;
                if (!['VictoryPose', 'DefeatPose'].includes(this.currentState)) this.play('Idle');
            });
        }

        makePoseClip(name, duration, poses) {
            const times = poses.map(pose => pose.time);
            const boneKeys = new Set();
            poses.forEach(pose => Object.keys(pose.bones).forEach(key => boneKeys.add(key)));
            const tracks = [];
            boneKeys.forEach(key => {
                const bone = this.bones.get(this.profile[key]);
                if (!bone) throw new Error('Missing mapped bone for combat track: ' + key);
                const base = bone.userData.jepsRestQuaternion || bone.quaternion;
                const values = [];
                poses.forEach(pose => {
                    const offsets = pose.bones[key] || {};
                    const rotation = offsets.rotation || [0, 0, 0];
                    const offset = new this.THREE.Quaternion().setFromEuler(
                        new this.THREE.Euler(rotation[0], rotation[1], rotation[2], 'XYZ'));
                    const quaternion = base.clone().multiply(offset);
                    values.push(quaternion.x, quaternion.y, quaternion.z, quaternion.w);
                });
                tracks.push(new this.THREE.QuaternionKeyframeTrack(
                    bone.name + '.quaternion', times, values));
            });

            const hips = this.bones.get(this.profile.hips);
            if (hips && poses.some(pose => pose.bones.hips && pose.bones.hips.position)) {
                const base = hips.userData.jepsRestPosition || hips.position;
                const values = [];
                poses.forEach(pose => {
                    const offset = (pose.bones.hips && pose.bones.hips.position) || [0, 0, 0];
                    values.push(base.x + offset[0], base.y + offset[1], base.z + offset[2]);
                });
                tracks.push(new this.THREE.VectorKeyframeTrack(
                    this.profile.hips + '.position', times, values));
            }
            const clip = new this.THREE.AnimationClip('JEPS_' + name, duration, tracks);
            this.customClips.set(normalizeName(name), clip);
        }

        createCombatClips() {
            const p = (time, bones) => ({ time, bones: bones || {} });
            this.makePoseClip('QuickSlash', .86, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.2, 0] }, spine: { rotation: [0, -.26, 0] },
                    chest: { rotation: [0, -.16, 0] }, shoulderR: { rotation: [-.42, -.24, -.82] },
                    elbowR: { rotation: [-.68, 0, 0] }, handR: { rotation: [0, 0, -.18] },
                    shoulderL: { rotation: [.1, 0, .22] }, elbowL: { rotation: [-.35, 0, 0] },
                    thighL: { rotation: [.14, 0, .04] }, thighR: { rotation: [-.1, 0, -.03] }
                }), p(.38, {
                    hips: { rotation: [0, .24, 0], position: [0, 0, .14] },
                    spine: { rotation: [0, .42, 0] }, chest: { rotation: [0, .24, 0] },
                    shoulderR: { rotation: [.5, .34, .82] }, elbowR: { rotation: [-.26, 0, .08] },
                    handR: { rotation: [0, .08, .28] }, shoulderL: { rotation: [-.18, 0, -.12] },
                    elbowL: { rotation: [-.5, 0, 0] }, thighL: { rotation: [.2, 0, .04] },
                    kneeL: { rotation: [-.18, 0, 0] }
                }), p(.58, {
                    hips: { rotation: [0, .12, 0], position: [0, 0, .08] },
                    spine: { rotation: [0, .18, 0] }, shoulderR: { rotation: [.18, .1, .32] },
                    elbowR: { rotation: [-.3, 0, 0] }
                }), p(.86)
            ]);
            this.makePoseClip('HeavySlash', 1.28, [
                p(0), p(.2, {
                    hips: { rotation: [0, -.32, 0], position: [0, -.05, -.03] },
                    spine: { rotation: [-.1, -.32, -.05] }, chest: { rotation: [-.12, -.18, 0] },
                    shoulderR: { rotation: [-1.05, -.22, -1.02] }, elbowR: { rotation: [-.9, 0, 0] },
                    handR: { rotation: [0, 0, -.2] }, shoulderL: { rotation: [-.38, 0, .56] },
                    elbowL: { rotation: [-.6, 0, 0] }, thighL: { rotation: [.24, 0, 0] },
                    thighR: { rotation: [.32, 0, 0] }, kneeL: { rotation: [-.36, 0, 0] },
                    kneeR: { rotation: [-.42, 0, 0] }
                }), p(.46, {
                    hips: { rotation: [0, -.24, 0], position: [0, .01, -.02] },
                    spine: { rotation: [-.2, -.34, -.08] }, chest: { rotation: [-.18, -.18, 0] },
                    shoulderR: { rotation: [-1.85, -.16, -.72] }, elbowR: { rotation: [-.78, 0, 0] },
                    shoulderL: { rotation: [-.48, 0, .45] }, elbowL: { rotation: [-.62, 0, 0] },
                    thighL: { rotation: [.25, 0, 0] }, thighR: { rotation: [.3, 0, 0] }
                }), p(.68, {
                    hips: { rotation: [0, .34, 0], position: [0, .04, .2] },
                    spine: { rotation: [.16, .44, 0] }, chest: { rotation: [.1, .25, 0] },
                    shoulderR: { rotation: [.95, .38, .68] }, elbowR: { rotation: [-.42, 0, .05] },
                    handR: { rotation: [0, .08, .3] }, shoulderL: { rotation: [.12, 0, -.14] },
                    elbowL: { rotation: [-.32, 0, 0] }, thighL: { rotation: [.05, 0, 0] },
                    thighR: { rotation: [.08, 0, 0] }, kneeL: { rotation: [-.08, 0, 0] },
                    kneeR: { rotation: [-.1, 0, 0] }
                }), p(.92, {
                    hips: { rotation: [0, .16, 0], position: [0, 0, .08] },
                    spine: { rotation: [0, .18, 0] }, shoulderR: { rotation: [.28, .1, .28] },
                    elbowR: { rotation: [-.32, 0, 0] }
                }), p(1.28)
            ]);
            this.makePoseClip('ThrustAttack', .92, [
                p(0), p(.22, {
                    hips: { rotation: [0, -.18, 0], position: [0, -.04, -.04] },
                    spine: { rotation: [0, -.22, 0] }, shoulderR: { rotation: [-.26, -.28, -.66] },
                    elbowR: { rotation: [-1.1, 0, 0] }, handR: { rotation: [0, 0, -.12] },
                    shoulderL: { rotation: [-.2, 0, .3] }, elbowL: { rotation: [-.38, 0, 0] },
                    thighL: { rotation: [.18, 0, 0] }, thighR: { rotation: [.23, 0, 0] },
                    kneeR: { rotation: [-.24, 0, 0] }
                }), p(.43, {
                    hips: { rotation: [0, .18, 0], position: [0, .02, .28] },
                    spine: { rotation: [0, .32, 0] }, chest: { rotation: [0, .16, 0] },
                    shoulderR: { rotation: [.24, .38, .4] }, elbowR: { rotation: [-.12, 0, 0] },
                    handR: { rotation: [0, .12, .08] }, shoulderL: { rotation: [.08, 0, -.08] },
                    thighL: { rotation: [.32, 0, 0] }, kneeL: { rotation: [-.3, 0, 0] },
                    thighR: { rotation: [.02, 0, 0] }, kneeR: { rotation: [-.05, 0, 0] }
                }), p(.57, {
                    hips: { rotation: [0, .18, 0], position: [0, .02, .24] },
                    shoulderR: { rotation: [.2, .38, .4] }, elbowR: { rotation: [-.12, 0, 0] }
                }), p(.92)
            ]);
            this.makePoseClip('ComboAttack', 1.98, [
                p(0), p(.17, {
                    hips: { rotation: [0, -.18, 0] }, spine: { rotation: [0, -.28, 0] },
                    shoulderR: { rotation: [-.4, -.2, -.78] }, elbowR: { rotation: [-.72, 0, 0] },
                    shoulderL: { rotation: [.08, 0, .18] }, elbowL: { rotation: [-.28, 0, 0] }
                }), p(.38, {
                    hips: { rotation: [0, .24, 0], position: [0, 0, .11] },
                    spine: { rotation: [0, .36, 0] }, shoulderR: { rotation: [.5, .25, .75] },
                    elbowR: { rotation: [-.22, 0, .08] }, shoulderL: { rotation: [-.12, 0, -.1] }
                }), p(.54, {
                    hips: { rotation: [0, .1, 0] }, shoulderR: { rotation: [.08, .12, .22] },
                    elbowR: { rotation: [-.3, 0, 0] }
                }), p(.72, {
                    hips: { rotation: [0, -.24, 0] }, spine: { rotation: [0, -.34, 0] },
                    shoulderR: { rotation: [-.28, -.28, -.75] }, elbowR: { rotation: [-.68, 0, 0] },
                    shoulderL: { rotation: [.22, 0, .25] }
                }), p(.96, {
                    hips: { rotation: [0, .28, 0], position: [0, 0, .12] },
                    spine: { rotation: [0, .42, 0] }, shoulderR: { rotation: [.52, .35, .76] },
                    elbowR: { rotation: [-.2, 0, .12] }, shoulderL: { rotation: [-.18, 0, -.16] }
                }), p(1.14, {
                    hips: { rotation: [0, -.28, 0], position: [0, -.04, -.03] },
                    spine: { rotation: [-.08, -.34, 0] }, shoulderR: { rotation: [-1.5, -.12, -.7] },
                    elbowR: { rotation: [-.72, 0, 0] }, shoulderL: { rotation: [-.3, 0, .3] },
                    thighL: { rotation: [.2, 0, 0] }, thighR: { rotation: [.2, 0, 0] }
                }), p(1.36, {
                    hips: { rotation: [0, .34, 0], position: [0, .02, .2] },
                    spine: { rotation: [.12, .42, 0] }, shoulderR: { rotation: [.92, .35, .65] },
                    elbowR: { rotation: [-.3, 0, .08] }, shoulderL: { rotation: [.08, 0, -.12] }
                }), p(1.62, {
                    hips: { rotation: [0, .12, 0], position: [0, 0, .05] },
                    spine: { rotation: [0, .14, 0] }, shoulderR: { rotation: [.2, .08, .24] },
                    elbowR: { rotation: [-.28, 0, 0] }
                }), p(1.98)
            ]);
            this.makePoseClip('DrawSlash', 1.16, [
                p(0, {
                    hips: { rotation: [0, -.14, 0] }, spine: { rotation: [0, -.16, 0] },
                    shoulderR: { rotation: [-.6, -.22, -.8] }, elbowR: { rotation: [-.9, 0, 0] },
                    handR: { rotation: [0, 0, -.2] }, shoulderL: { rotation: [.18, 0, .22] }
                }), p(.25, {
                    hips: { rotation: [0, -.18, 0] }, spine: { rotation: [0, -.2, 0] },
                    shoulderR: { rotation: [-.95, -.18, -.94] }, elbowR: { rotation: [-.85, 0, 0] },
                    handR: { rotation: [0, 0, -.2] }, shoulderL: { rotation: [.2, 0, .25] }
                }), p(.43, {
                    hips: { rotation: [0, .18, 0], position: [0, 0, .08] },
                    spine: { rotation: [0, .3, 0] }, shoulderR: { rotation: [.26, .32, .72] },
                    elbowR: { rotation: [-.26, 0, .08] }, handR: { rotation: [0, .1, .2] },
                    shoulderL: { rotation: [-.16, 0, -.1] }
                }), p(.68, {
                    hips: { rotation: [0, .12, 0] }, shoulderR: { rotation: [.12, .12, .28] },
                    elbowR: { rotation: [-.28, 0, 0] }
                }), p(1.16)
            ]);
            this.makePoseClip('DrawWeapon', .72, [
                p(0, {
                    hips: { rotation: [0, -.12, 0] }, spine: { rotation: [0, -.12, 0] },
                    shoulderR: { rotation: [-.58, -.16, -.72] }, elbowR: { rotation: [-.88, 0, 0] },
                    handR: { rotation: [0, 0, -.16] }, shoulderL: { rotation: [.12, 0, .18] }
                }), p(.2, {
                    hips: { rotation: [0, -.16, 0] }, spine: { rotation: [0, -.18, 0] },
                    shoulderR: { rotation: [-.88, -.12, -.86] }, elbowR: { rotation: [-.78, 0, 0] },
                    handR: { rotation: [0, 0, -.12] }, shoulderL: { rotation: [.16, 0, .2] }
                }), p(.42, {
                    hips: { rotation: [0, .16, 0], position: [0, 0, .05] },
                    spine: { rotation: [0, .22, 0] }, shoulderR: { rotation: [.2, .28, .62] },
                    elbowR: { rotation: [-.3, 0, .08] }, handR: { rotation: [0, .08, .18] },
                    shoulderL: { rotation: [-.08, 0, -.08] }
                }), p(.72)
            ]);
            this.makePoseClip('SwordBlock', .7, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.08, 0] }, spine: { rotation: [0, -.12, 0] },
                    shoulderR: { rotation: [-.82, -.14, -.62] }, elbowR: { rotation: [-.72, 0, 0] },
                    shoulderL: { rotation: [-.66, .12, .58] }, elbowL: { rotation: [-.72, 0, 0] },
                    handL: { rotation: [0, 0, .12] }
                }), p(.36, {
                    hips: { rotation: [0, -.1, 0] }, spine: { rotation: [0, -.12, 0] },
                    shoulderR: { rotation: [-.86, -.12, -.62] }, elbowR: { rotation: [-.7, 0, 0] },
                    shoulderL: { rotation: [-.7, .12, .58] }, elbowL: { rotation: [-.7, 0, 0] }
                }), p(.7)
            ]);
            this.makePoseClip('HighGuard', .72, [
                p(0), p(.22, {
                    hips: { rotation: [0, -.08, 0] }, shoulderR: { rotation: [-1.85, 0, -.5] },
                    elbowR: { rotation: [-.5, 0, 0] }, shoulderL: { rotation: [-.42, 0, .45] },
                    elbowL: { rotation: [-.6, 0, 0] }, spine: { rotation: [-.08, 0, 0] }
                }), p(.45, {
                    shoulderR: { rotation: [-1.72, 0, -.42] }, elbowR: { rotation: [-.5, 0, 0] },
                    shoulderL: { rotation: [-.4, 0, .45] }, elbowL: { rotation: [-.6, 0, 0] }
                }), p(.72)
            ]);
            this.makePoseClip('LowGuard', .72, [
                p(0), p(.2, {
                    hips: { rotation: [0, 0, .12], position: [0, -.1, -.02] },
                    spine: { rotation: [.16, 0, 0] }, shoulderR: { rotation: [.22, -.12, -.66] },
                    elbowR: { rotation: [-.74, 0, 0] }, shoulderL: { rotation: [.35, 0, .48] },
                    elbowL: { rotation: [-.76, 0, 0] }, thighL: { rotation: [.28, 0, 0] },
                    thighR: { rotation: [.3, 0, 0] }, kneeL: { rotation: [-.42, 0, 0] },
                    kneeR: { rotation: [-.44, 0, 0] }
                }), p(.48, {
                    hips: { rotation: [0, 0, .1], position: [0, -.08, -.02] },
                    shoulderR: { rotation: [.2, -.1, -.62] }, elbowR: { rotation: [-.7, 0, 0] },
                    shoulderL: { rotation: [.32, 0, .46] }, elbowL: { rotation: [-.72, 0, 0] }
                }), p(.72)
            ]);
            this.makePoseClip('Parry', .78, [
                p(0), p(.16, {
                    hips: { rotation: [0, -.2, 0] }, spine: { rotation: [0, -.25, 0] },
                    shoulderR: { rotation: [-.92, -.22, -.72] }, elbowR: { rotation: [-.7, 0, 0] },
                    shoulderL: { rotation: [-.4, 0, .35] }
                }), p(.3, {
                    hips: { rotation: [0, .18, 0] }, spine: { rotation: [0, .24, 0] },
                    shoulderR: { rotation: [.16, .24, .66] }, elbowR: { rotation: [-.24, 0, .06] },
                    shoulderL: { rotation: [-.52, 0, .48] }, elbowL: { rotation: [-.45, 0, 0] }
                }), p(.48, {
                    hips: { rotation: [0, .28, 0], position: [0, 0, .08] },
                    spine: { rotation: [0, .32, 0] }, shoulderR: { rotation: [.55, .28, .76] },
                    elbowR: { rotation: [-.2, 0, .08] }, shoulderL: { rotation: [-.18, 0, -.12] }
                }), p(.78)
            ]);
            this.makePoseClip('DodgeLeft', .68, [
                p(0), p(.18, {
                    hips: { rotation: [0, .18, .16], position: [0, -.12, 0] },
                    spine: { rotation: [.12, .12, .18] }, shoulderR: { rotation: [-.3, 0, -.3] },
                    shoulderL: { rotation: [-.32, 0, .3] }, thighL: { rotation: [.35, 0, .12] },
                    thighR: { rotation: [.28, 0, -.1] }, kneeL: { rotation: [-.44, 0, 0] },
                    kneeR: { rotation: [-.35, 0, 0] }
                }), p(.42, {
                    hips: { rotation: [0, -.12, -.1], position: [0, -.04, 0] },
                    spine: { rotation: [0, -.1, -.12] }, shoulderR: { rotation: [-.18, 0, -.15] },
                    shoulderL: { rotation: [-.2, 0, .2] }
                }), p(.68)
            ]);
            this.makePoseClip('DodgeRight', .68, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.18, -.16], position: [0, -.12, 0] },
                    spine: { rotation: [.12, -.12, -.18] }, shoulderR: { rotation: [-.32, 0, -.3] },
                    shoulderL: { rotation: [-.3, 0, .32] }, thighL: { rotation: [.28, 0, .1] },
                    thighR: { rotation: [.35, 0, -.12] }, kneeL: { rotation: [-.35, 0, 0] },
                    kneeR: { rotation: [-.44, 0, 0] }
                }), p(.42, {
                    hips: { rotation: [0, .12, .1], position: [0, -.04, 0] },
                    spine: { rotation: [0, .1, .12] }, shoulderR: { rotation: [-.18, 0, -.15] },
                    shoulderL: { rotation: [-.2, 0, .2] }
                }), p(.68)
            ]);
            this.makePoseClip('Backstep', .62, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.12, 0], position: [0, -.08, -.04] },
                    spine: { rotation: [.1, -.12, 0] }, shoulderR: { rotation: [-.5, -.14, -.42] },
                    elbowR: { rotation: [-.58, 0, 0] }, shoulderL: { rotation: [-.28, 0, .3] },
                    thighL: { rotation: [.3, 0, 0] }, thighR: { rotation: [.18, 0, 0] },
                    kneeL: { rotation: [-.42, 0, 0] }
                }), p(.4, {
                    hips: { rotation: [0, 0, 0], position: [0, 0, -.02] },
                    spine: { rotation: [0, 0, 0] }, shoulderR: { rotation: [-.28, 0, -.3] }
                }), p(.62)
            ]);
            this.makePoseClip('LightHit', .52, [
                p(0), p(.12, {
                    hips: { rotation: [0, .08, -.16], position: [0, -.04, -.04] },
                    spine: { rotation: [.18, .14, -.16] }, chest: { rotation: [.12, .1, -.08] },
                    shoulderL: { rotation: [.3, 0, .32] }, shoulderR: { rotation: [.24, 0, -.3] },
                    handR: { rotation: [.08, 0, -.14] }
                }), p(.52)
            ]);
            this.makePoseClip('HeavyHit', .72, [
                p(0), p(.14, {
                    hips: { rotation: [.08, -.12, .2], position: [0, -.12, -.12] },
                    spine: { rotation: [.34, -.16, .28] }, chest: { rotation: [.2, -.12, .16] },
                    shoulderL: { rotation: [.58, 0, .42] }, shoulderR: { rotation: [.52, 0, -.42] },
                    elbowL: { rotation: [-.3, 0, -.15] }, elbowR: { rotation: [-.28, 0, .15] },
                    thighL: { rotation: [.28, 0, .06] }, thighR: { rotation: [.3, 0, -.06] }
                }), p(.72)
            ]);
            this.makePoseClip('Stagger', .96, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.2, .18], position: [0, -.1, -.1] },
                    spine: { rotation: [.28, -.18, .22] }, shoulderL: { rotation: [.52, 0, .42] },
                    shoulderR: { rotation: [.42, 0, -.4] }, elbowL: { rotation: [-.42, 0, -.1] },
                    elbowR: { rotation: [-.35, 0, .12] }, thighL: { rotation: [.2, 0, 0] },
                    thighR: { rotation: [.28, 0, 0] }, kneeL: { rotation: [-.32, 0, 0] }
                }), p(.48, {
                    hips: { rotation: [0, .12, -.12], position: [0, -.05, -.04] },
                    spine: { rotation: [.14, .08, -.16] }, shoulderL: { rotation: [.24, 0, .24] },
                    shoulderR: { rotation: [.28, 0, -.24] }
                }), p(.96)
            ]);
            this.makePoseClip('Knockback', .78, [
                p(0), p(.15, {
                    hips: { rotation: [.14, -.12, .18], position: [0, -.14, -.17] },
                    spine: { rotation: [.42, -.18, .28] }, chest: { rotation: [.2, -.14, .12] },
                    shoulderL: { rotation: [.72, 0, .5] }, shoulderR: { rotation: [.68, 0, -.5] },
                    elbowL: { rotation: [-.36, 0, -.12] }, elbowR: { rotation: [-.36, 0, .12] },
                    thighL: { rotation: [.24, 0, 0] }, thighR: { rotation: [.32, 0, 0] },
                    kneeL: { rotation: [-.4, 0, 0] }, kneeR: { rotation: [-.4, 0, 0] }
                }), p(.78)
            ]);
            this.makePoseClip('Recover', .64, [
                p(0, {
                    hips: { rotation: [0, 0, .14], position: [0, -.08, 0] },
                    spine: { rotation: [.14, 0, .12] }, shoulderR: { rotation: [.25, 0, -.2] },
                    shoulderL: { rotation: [.25, 0, .2] }, thighL: { rotation: [.16, 0, 0] },
                    thighR: { rotation: [.16, 0, 0] }
                }), p(.28, {
                    hips: { rotation: [0, 0, .06], position: [0, -.03, 0] },
                    spine: { rotation: [.06, 0, .04] }, shoulderR: { rotation: [.12, 0, -.1] },
                    shoulderL: { rotation: [.12, 0, .1] }
                }), p(.64)
            ]);
            this.makePoseClip('CounterAttack', 1.12, [
                p(0), p(.18, {
                    hips: { rotation: [0, -.22, 0] }, spine: { rotation: [0, -.28, 0] },
                    shoulderR: { rotation: [-.82, -.18, -.78] }, elbowR: { rotation: [-.72, 0, 0] },
                    shoulderL: { rotation: [-.48, 0, .42] }, elbowL: { rotation: [-.6, 0, 0] }
                }), p(.34, {
                    hips: { rotation: [0, .12, 0] }, spine: { rotation: [0, .2, 0] },
                    shoulderR: { rotation: [.18, .25, .62] }, elbowR: { rotation: [-.24, 0, .06] },
                    shoulderL: { rotation: [-.62, 0, .55] }, elbowL: { rotation: [-.7, 0, 0] }
                }), p(.58, {
                    hips: { rotation: [0, .28, 0], position: [0, 0, .16] },
                    spine: { rotation: [0, .4, 0] }, shoulderR: { rotation: [.7, .32, .78] },
                    elbowR: { rotation: [-.2, 0, .08] }, shoulderL: { rotation: [-.14, 0, -.12] }
                }), p(.78, {
                    hips: { rotation: [0, .12, 0], position: [0, 0, .06] },
                    shoulderR: { rotation: [.2, .08, .24] }, elbowR: { rotation: [-.26, 0, 0] }
                }), p(1.12)
            ]);
            this.makePoseClip('SpecialAttack', 1.5, [
                p(0), p(.3, {
                    hips: { rotation: [0, -.28, 0], position: [0, -.06, -.06] },
                    spine: { rotation: [-.12, -.36, 0] }, chest: { rotation: [-.08, -.18, 0] },
                    shoulderR: { rotation: [-1.5, -.12, -.82] }, elbowR: { rotation: [-.72, 0, 0] },
                    shoulderL: { rotation: [-.58, 0, .62] }, elbowL: { rotation: [-.62, 0, 0] },
                    thighL: { rotation: [.2, 0, 0] }, thighR: { rotation: [.28, 0, 0] },
                    kneeL: { rotation: [-.3, 0, 0] }, kneeR: { rotation: [-.32, 0, 0] }
                }), p(.58, {
                    hips: { rotation: [0, .35, 0], position: [0, .04, .28] },
                    spine: { rotation: [.12, .48, 0] }, chest: { rotation: [.08, .25, 0] },
                    shoulderR: { rotation: [1.15, .4, .72] }, elbowR: { rotation: [-.28, 0, .08] },
                    shoulderL: { rotation: [.16, 0, -.12] }, thighL: { rotation: [.28, 0, 0] },
                    kneeL: { rotation: [-.22, 0, 0] }
                }), p(.82, {
                    hips: { rotation: [0, .18, 0], position: [0, 0, .12] },
                    spine: { rotation: [0, .2, 0] }, shoulderR: { rotation: [.22, .1, .24] },
                    elbowR: { rotation: [-.3, 0, 0] }
                }), p(1.5)
            ]);
            this.makePoseClip('VictoryPose', 1.3, [
                p(0), p(.38, {
                    hips: { rotation: [0, .08, 0] }, spine: { rotation: [-.08, .08, 0] },
                    shoulderR: { rotation: [-1.55, .04, -.4] }, elbowR: { rotation: [-.32, 0, 0] },
                    shoulderL: { rotation: [-.18, 0, .12] }, elbowL: { rotation: [-.28, 0, 0] }
                }), p(1.3, {
                    hips: { rotation: [0, .08, 0] }, spine: { rotation: [-.08, .08, 0] },
                    shoulderR: { rotation: [-1.55, .04, -.4] }, elbowR: { rotation: [-.32, 0, 0] },
                    shoulderL: { rotation: [-.18, 0, .12] }, elbowL: { rotation: [-.28, 0, 0] }
                })
            ]);
            this.makePoseClip('DefeatPose', 1.3, [
                p(0), p(.45, {
                    hips: { rotation: [0, 0, .2], position: [0, -.28, 0] },
                    spine: { rotation: [.56, 0, .18] }, shoulderL: { rotation: [.52, 0, .24] },
                    shoulderR: { rotation: [.5, 0, -.24] }, elbowL: { rotation: [-.24, 0, .14] },
                    elbowR: { rotation: [-.22, 0, -.12] }, thighL: { rotation: [.18, 0, 0] },
                    thighR: { rotation: [.18, 0, 0] }
                }), p(1.3, {
                    hips: { rotation: [0, 0, .2], position: [0, -.28, 0] },
                    spine: { rotation: [.56, 0, .18] }, shoulderL: { rotation: [.52, 0, .24] },
                    shoulderR: { rotation: [.5, 0, -.24] }, elbowL: { rotation: [-.24, 0, .14] },
                    elbowR: { rotation: [-.22, 0, -.12] }, thighL: { rotation: [.18, 0, 0] },
                    thighR: { rotation: [.18, 0, 0] }
                })
            ]);
        }

        findClip(name) {
            const requested = normalizeName(name);
            const key = this.aliases[requested] || requested;
            if (this.customClips.has(key)) return this.customClips.get(key);
            return this.nativeClips.get(key) || null;
        }

        play(name) {
            const requested = normalizeName(name);
            const key = this.aliases[requested] || requested;
            const clip = this.findClip(name);
            if (!clip) return false;
            const loop = ['idle', 'walk', 'run'].includes(key);
            const action = this.mixer.clipAction(clip);
            const fade = loop ? .16 : .1;
            if (this.activeAction && this.activeAction !== action) this.activeAction.fadeOut(fade);
            action.reset();
            action.enabled = true;
            action.setLoop(loop ? this.THREE.LoopRepeat : this.THREE.LoopOnce, loop ? Infinity : 1);
            action.clampWhenFinished = !loop;
            action.timeScale = loop ? 1 : 1.28;
            action.fadeIn(fade).play();
            this.activeAction = action;
            this.currentState = clip.name.replace('JEPS_', '');
            this.currentDuration = clip.duration;
            this.elapsed = 0;
            if (this.weapon) {
                if (key === 'drawslash' || key === 'drawweapon') this.weapon.setDrawn(false);
                else if (key !== 'idle' && key !== 'walk' && key !== 'run') this.weapon.setDrawn(true);
            }
            return true;
        }

        getProgress() {
            return this.currentDuration ? Math.min(1, this.elapsed / this.currentDuration) : 0;
        }

        getStrikePhase() {
            const windows = {
                quickslash: [.22, .68], heavyslash: [.43, .73], thrustattack: [.32, .68],
                comboattack: [.16, .76], drawslash: [.35, .7],
                counterattack: [.22, .72], specialattack: [.34, .7]
            };
            const key = normalizeName(this.currentState);
            const window = windows[key];
            const progress = this.getProgress();
            if (!window || progress < window[0] || progress > window[1]) return null;
            return (progress - window[0]) / (window[1] - window[0]);
        }

        update(delta) {
            const loop = ['Idle', 'Walk', 'Run'].includes(this.currentState);
            const timeScale = loop ? 1 : 1.28;
            this.elapsed += delta * timeScale;
            if (this.currentState === 'DrawWeapon' && this.elapsed >= .3 && this.weapon) {
                this.weapon.setDrawn(true);
            }
            if (this.currentState === 'DrawSlash' && this.elapsed >= .3 && this.weapon) {
                this.weapon.setDrawn(true);
            }
            this.mixer.update(delta * timeScale);
        }

        dispose() {
            this.mixer.stopAllAction();
        }
    }

    async function initialize() {
        if (state.ready || state.disposed) return;
        if (state.loading) return state.loading;
        state.loading = (async () => {
            setStatus('Đang tải Three.js và mô hình Samurai/Ronin...');
            const [THREE, loaderModule] = await Promise.all([
                import('three'),
                import('three/addons/loaders/GLTFLoader.js')
            ]);
            state.THREE = THREE;
            initializeRenderer(THREE);
            const loader = new loaderModule.GLTFLoader();
            const entries = await Promise.all(Object.entries(modelUrls).map(async ([id, url]) => {
                const gltf = await loader.loadAsync(url);
                let skinnedMeshes = 0;
                const bones = new Set();
                const profile = boneProfiles[id];
                gltf.scene.traverse(object => {
                    if (object.isSkinnedMesh) {
                        skinnedMeshes++;
                        object.castShadow = true;
                        object.receiveShadow = true;
                    }
                    if (object.isBone) {
                        bones.add(object.name);
                        object.userData.jepsRestQuaternion = object.quaternion.clone();
                        object.userData.jepsRestPosition = object.position.clone();
                    }
                });
                if (!skinnedMeshes || !gltf.animations.length) {
                    throw new Error('Model ' + id + ' is missing its rig or animation clips.');
                }
                const missingBones = Object.entries(profile)
                    .filter(([key, name]) => typeof name === 'string' && !bones.has(name))
                    .map(([key, name]) => key + ':' + name);
                const clipNames = new Set(gltf.animations.map(clip => normalizeName(clip.name)));
                const missingClips = ['idle', 'walk', 'run'].filter(name => !clipNames.has(name));
                if (missingBones.length || missingClips.length) {
                    throw new Error('Model ' + id + ' is missing combat bones or locomotion clips: '
                        + missingBones.concat(missingClips).join(', '));
                }
                return [id, {
                    scene: gltf.scene,
                    animations: gltf.animations,
                    skinnedMeshes,
                    profile
                }];
            }));
            state.models = Object.fromEntries(entries);
            state.ready = true;
            buildEnvironment();
            rebuildActors();
            beginIntro();
            state.queuedEvents.splice(0).forEach(event => handleEvent(event));
            setStatus('Samurai và Ronin đã được gắn katana vào xương bàn tay; combat animation sẵn sàng.');
            scheduleRender();
        })().catch(error => {
            console.error('Unable to load the Three.js Samurai Arena.', error);
            if (state.renderer) state.renderer.dispose();
            state.renderer = null;
            container.classList.add('samurai-scene-error');
            setStatus('Không tải được mô hình 3D. Câu hỏi và trận đấu vẫn hoạt động bình thường.');
        });
        return state.loading;
    }

    function initializeRenderer(THREE) {
        state.renderer = new THREE.WebGLRenderer({
            canvas,
            antialias: false,
            alpha: false,
            powerPreference: 'high-performance'
        });
        state.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1));
        state.renderer.outputColorSpace = THREE.SRGBColorSpace;
        state.renderer.shadowMap.enabled = true;
        state.renderer.shadowMap.type = THREE.PCFSoftShadowMap;
        state.scene = new THREE.Scene();
        state.camera = new THREE.PerspectiveCamera(30, 1, .1, 100);
        state.camera.position.set(0, 3.35, 5.9);
        state.camera.lookAt(0, 1.15, 0);
        state.cameraBasePosition = state.camera.position.clone();
        state.clock = new THREE.Clock();

        const hemisphere = new THREE.HemisphereLight(0xe8f5ff, 0x4a382c, 2.15);
        state.scene.add(hemisphere);
        const sunlight = new THREE.DirectionalLight(0xffe6c6, 3.1);
        sunlight.position.set(-4, 8, 5);
        sunlight.castShadow = true;
        sunlight.shadow.camera.left = -8;
        sunlight.shadow.camera.right = 8;
        sunlight.shadow.camera.top = 8;
        sunlight.shadow.camera.bottom = -8;
        sunlight.shadow.bias = -.00025;
        state.sunlight = sunlight;
        state.scene.add(sunlight);
        state.slash = new THREE.Mesh(
            new THREE.TorusGeometry(.72, .038, 6, 36, Math.PI * .82),
            new THREE.MeshBasicMaterial({ color: 0xbaf5ff, transparent: true, opacity: .9, depthWrite: false })
        );
        state.slash.rotation.set(.15, 0, -.55);
        state.slash.visible = false;
        state.scene.add(state.slash);
        state.sparks = createSparks(THREE);
        state.scene.add(state.sparks.points);

        state.resizeObserver = new ResizeObserver(resizeRenderer);
        state.resizeObserver.observe(container);
        state.visibilityObserver = new IntersectionObserver(entries => {
            state.visible = entries.some(entry => entry.isIntersecting);
            if (state.visible) scheduleRender();
            else if (state.animationFrame) {
                cancelAnimationFrame(state.animationFrame);
                state.animationFrame = 0;
            }
        });
        state.visibilityObserver.observe(container);
        document.addEventListener('visibilitychange', updateVisibility);
        canvas.addEventListener('webglcontextlost', handleContextLost);
        canvas.addEventListener('webglcontextrestored', handleContextRestored);
        resizeRenderer();
        applyQuality();
        container.classList.remove('samurai-webgl-fallback', 'samurai-scene-error');
    }

    function applyQuality() {
        if (!state.renderer || !state.THREE) return;
        const settings = {
            low: { pixelRatio: 1, shadows: false, shadowMapSize: 512 },
            medium: { pixelRatio: 1, shadows: false, shadowMapSize: 512 },
            high: { pixelRatio: 1.25, shadows: true, shadowMapSize: 768 }
        }[state.quality];
        state.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, settings.pixelRatio));
        state.renderer.shadowMap.enabled = settings.shadows;
        if (state.sunlight) {
            state.sunlight.castShadow = settings.shadows;
            state.sunlight.shadow.mapSize.set(settings.shadowMapSize, settings.shadowMapSize);
            state.sunlight.shadow.needsUpdate = true;
        }
        resizeRenderer();
    }

    function resizeRenderer() {
        if (!state.renderer || !state.camera) return;
        const rect = container.getBoundingClientRect();
        if (!rect.width || !rect.height) return;
        state.renderer.setSize(rect.width, rect.height, false);
        state.camera.aspect = rect.width / rect.height;
        state.camera.updateProjectionMatrix();
        scheduleRender();
    }

    function updateVisibility() {
        if (document.hidden) {
            if (state.animationFrame) cancelAnimationFrame(state.animationFrame);
            state.animationFrame = 0;
        } else {
            scheduleRender();
        }
    }

    function handleContextLost(event) {
        event.preventDefault();
        setStatus('Tạm dừng cảnh 3D do WebGL bị gián đoạn; trận đấu vẫn hoạt động.');
    }

    function handleContextRestored() {
        setStatus('WebGL đã khôi phục; đang tiếp tục dựng cảnh.');
        scheduleRender();
    }

    function createMaterial(THREE, color, options) {
        return new THREE.MeshStandardMaterial(Object.assign({ color, roughness: .82 }, options));
    }

    function makeMesh(geometry, material, x, y, z, group, rotation) {
        const mesh = new state.THREE.Mesh(geometry, material);
        mesh.position.set(x, y, z);
        if (rotation) mesh.rotation.set(rotation[0] || 0, rotation[1] || 0, rotation[2] || 0);
        mesh.castShadow = true;
        mesh.receiveShadow = true;
        group.add(mesh);
        return mesh;
    }

    function addBox(group, x, y, z, sx, sy, sz, color, options, rotation) {
        const geometry = new state.THREE.BoxGeometry(sx, sy, sz);
        return makeMesh(geometry, createMaterial(state.THREE, color, options), x, y, z, group, rotation);
    }

    function addCylinder(group, x, y, z, radiusTop, radiusBottom, height, color, segments) {
        const geometry = new state.THREE.CylinderGeometry(radiusTop, radiusBottom, height, segments || 10);
        return makeMesh(geometry, createMaterial(state.THREE, color), x, y, z, group);
    }

    function addSakuraTree(group, x, z, scale) {
        const trunk = addCylinder(group, x, scale * .85, z, .08 * scale, .15 * scale,
            1.7 * scale, 0x604335, 8);
        trunk.rotation.z = -.12;
        const branch = addCylinder(group, x + .32 * scale, 1.7 * scale, z, .045 * scale,
            .075 * scale, .9 * scale, 0x604335, 7);
        branch.rotation.z = -.76;
        const blossomMaterial = createMaterial(state.THREE, 0xf2a8bd, { roughness: .95 });
        const blossomGeometry = new state.THREE.IcosahedronGeometry(.42 * scale, 1);
        [
            [-.28, 2.2, 0], [.2, 2.55, .08], [.65, 2.15, -.08],
            [.72, 2.6, .1], [-.32, 2.72, -.05], [.18, 2.98, 0]
        ].forEach(([dx, y, dz]) => makeMesh(
            blossomGeometry, blossomMaterial, x + dx * scale, y * scale, z + dz * scale, group));
    }

    function addLantern(group, x, z) {
        addBox(group, x, .42, z, .48, .16, .42, 0x473634);
        addBox(group, x, .88, z, .3, .78, .3, 0x60403c);
        addBox(group, x, .9, z + .16, .18, .48, .025, 0xf6d99b,
            { emissive: 0x9d5425, emissiveIntensity: .65 });
        addBox(group, x, 1.34, z, .48, .13, .48, 0x493533);
        const cap = new state.THREE.ConeGeometry(.34, .24, 4);
        makeMesh(cap, createMaterial(state.THREE, 0x493533), x, 1.52, z, group, [0, Math.PI / 4, 0]);
    }

    function addFlag(group, x, y, z, color) {
        const geometry = new state.THREE.PlaneGeometry(.82, .5, 8, 5);
        const material = createMaterial(state.THREE, color, { side: state.THREE.DoubleSide, roughness: 1 });
        const flag = makeMesh(geometry, material, x, y, z, group);
        flag.userData.basePositions = geometry.attributes.position.array.slice();
        state.flags.push(flag);
        addCylinder(group, x - .43, y - .12, z, .025, .04, 1.5, 0x48372e, 6);
    }

    function buildTorii(group, x, z) {
        addCylinder(group, x - 1.9, 1.62, z, .13, .2, 3.25, 0x9e3932, 10);
        addCylinder(group, x + 1.9, 1.62, z, .13, .2, 3.25, 0x9e3932, 10);
        addBox(group, x, 3.2, z, 4.65, .25, .48, 0x7d302e);
        addBox(group, x, 3.43, z, 5.1, .16, .6, 0xb34739);
        addBox(group, x, 2.55, z, 3.6, .13, .3, 0x7d302e);
    }

    function buildFuji(group, x, z) {
        const mountain = new state.THREE.ConeGeometry(4.5, 5.7, 9);
        makeMesh(mountain, createMaterial(state.THREE, 0x82999d), x, 2.78, z, group,
            [0, Math.PI / 9, 0]);
        const snow = new state.THREE.ConeGeometry(1.65, 2.35, 9);
        makeMesh(snow, createMaterial(state.THREE, 0xe7eeeb), x, 4.42, z, group,
            [0, Math.PI / 9, 0]);
    }

    function buildTemple(group) {
        [-2.4, 2.4].forEach(x => [-3.6, -2.1].forEach(z => {
            addCylinder(group, x, 1.25, z, .12, .17, 2.5, 0x873d32, 10);
        }));
        addBox(group, 0, 2.5, -3.55, 5.2, .28, .36, 0x74352d);
        addBox(group, 0, 2.72, -3.55, 5.8, .14, .58, 0xb14b38);
        addBox(group, 0, 2.53, -2.1, 5.2, .25, .35, 0x74352d);
        addBox(group, 0, 2.72, -2.1, 5.8, .14, .58, 0xb14b38);
        addBox(group, 0, 3.05, -4.7, 4.4, .25, 2.5, 0x473934, null, [-.1, 0, 0]);
        addBox(group, 0, 3.42, -4.4, 4.9, .12, 2.75, 0x352f31, null, [-.08, 0, 0]);
        addBox(group, 0, 1.02, -4.2, 3.2, .22, 1.4, 0x9c8170);
        addLantern(group, -3.25, -.4);
        addLantern(group, 3.25, -.4);
        buildTorii(group, 0, -7.3);
        buildFuji(group, -5.3, -13.6);
        addFlag(group, -2.95, 2.1, -3.5, 0xa53d37);
        addFlag(group, 2.95, 2.1, -3.5, 0x36557b);
    }

    function buildSakuraGarden(group) {
        addBox(group, 0, .1, -4.8, 9.5, .2, 1.4, 0x93806a);
        addLantern(group, -3.4, -1.6);
        addLantern(group, 3.4, -1.8);
        addSakuraTree(group, -4.2, -3.8, 1.05);
        addSakuraTree(group, 4.25, -4.1, 1.05);
        addSakuraTree(group, -6.3, -6.5, .72);
        addSakuraTree(group, 6.2, -6.2, .74);
        buildTorii(group, 0, -8.1);
        buildFuji(group, -5.5, -14);
    }

    function buildBambooForest(group) {
        for (let index = 0; index < 36; index++) {
            const side = index % 2 === 0 ? -1 : 1;
            const row = Math.floor(index / 2);
            const x = side * (3.4 + (row % 4) * .75);
            const z = -1.2 - Math.floor(row / 4) * 1.15;
            const height = 4.2 + (row % 5) * .42;
            addCylinder(group, x, height / 2, z, .065, .085, height, 0x557852, 7);
            [1.1, 2.1, 3.1].forEach(y => {
                addBox(group, x, Math.min(height - .15, y), z, .14, .045, .12, 0xa2a66b);
            });
            const leaf = new state.THREE.ConeGeometry(.32, .9, 5);
            [-1, 1].forEach(direction => makeMesh(
                leaf, createMaterial(state.THREE, 0x47724d), x + direction * .22,
                Math.min(height - .2, 3.6), z, group, [0, 0, direction * .8]));
        }
        addFlag(group, -2.7, 2, -4.6, 0xe7d9bb);
    }

    function buildCastle(group) {
        addBox(group, 0, .55, -4.3, 7.2, .8, 2.2, 0xddd8c9);
        addBox(group, 0, 1.3, -4.45, 5.6, .8, 1.8, 0xe8e4d7);
        addBox(group, 0, 2.1, -4.55, 4, .8, 1.4, 0xf0eadb);
        addBox(group, 0, 2.55, -4.55, 4.5, .18, 1.8, 0x353d49);
        addBox(group, 0, 3.05, -4.55, 3.5, .15, 1.4, 0x414653);
        addBox(group, 0, 3.48, -4.55, 2.45, .13, 1.1, 0x343b47);
        [-2.5, 2.5].forEach(x => {
            addBox(group, x, 1.3, -3.8, .48, 1.9, .48, 0x733e35);
            addBox(group, x, 2.3, -3.8, .8, .12, .75, 0x373d48);
            addFlag(group, x, 2.55, -3.8, x < 0 ? 0x9e3f36 : 0x405986);
        });
        addSakuraTree(group, -4.8, -3.8, .72);
        addSakuraTree(group, 4.9, -4, .72);
    }

    function buildCyberpunk(group) {
        const THREE = state.THREE;
        const buildings = [
            [-5, 2.6, -6, 1.5, 5.2, 1.5, 0x252044],
            [-3.3, 1.9, -6.8, 1.2, 3.8, 1.2, 0x272b52],
            [4.6, 2.8, -6.4, 1.7, 5.6, 1.5, 0x2a2049],
            [2.8, 1.7, -7, 1.15, 3.4, 1.1, 0x22334b],
            [0, 2.2, -8.3, 1.35, 4.4, 1.3, 0x252743]
        ];
        buildings.forEach(([x, y, z, sx, sy, sz, color]) => {
            addBox(group, x, y, z, sx, sy, sz, color);
            const strips = Math.max(2, Math.floor(sy));
            for (let index = 0; index < strips; index++) {
                const neon = index % 2 ? 0x32d9ff : 0xff52c8;
                addBox(group, x, .5 + index * .72, z + sz / 2 + .015,
                    sx * .64, .055, .025, neon, { emissive: neon, emissiveIntensity: 1.4 });
            }
        });
        addBox(group, 0, 2.3, -3.8, 4.2, .16, .26, 0x2de4ff,
            { emissive: 0x14a9ff, emissiveIntensity: 1.8 });
        addBox(group, 0, 2.52, -3.8, 3.2, .12, .22, 0xf34fb9,
            { emissive: 0xb81c86, emissiveIntensity: 1.6 });
        const pink = new THREE.PointLight(0xff39c7, 5, 12);
        pink.position.set(-3, 4, -2);
        const blue = new THREE.PointLight(0x24bfff, 4, 12);
        blue.position.set(3.2, 3.6, -3);
        group.add(pink, blue);
    }

    function createPetals(group) {
        const THREE = state.THREE;
        const count = reducedMotion ? 0 : 72;
        if (!count) return;
        const positions = new Float32Array(count * 3);
        const velocities = [];
        for (let index = 0; index < count; index++) {
            positions[index * 3] = (Math.random() - .5) * 14;
            positions[index * 3 + 1] = Math.random() * 5 + .5;
            positions[index * 3 + 2] = (Math.random() - .5) * 12 - 2;
            velocities.push([Math.random() * .28 - .14, .25 + Math.random() * .35,
                Math.random() * .16 - .08, Math.random() * Math.PI * 2]);
        }
        const geometry = new THREE.BufferGeometry();
        const attribute = new THREE.BufferAttribute(positions, 3);
        attribute.setUsage(THREE.DynamicDrawUsage);
        geometry.setAttribute('position', attribute);
        const material = new THREE.PointsMaterial({
            color: state.arena === 'cyberpunk' ? 0x76eaff : 0xf4afc1,
            size: .075,
            transparent: true,
            opacity: .9,
            depthWrite: false,
            sizeAttenuation: true
        });
        state.petals = { points: new THREE.Points(geometry, material), velocities };
        group.add(state.petals.points);
    }

    function disposeGroup(group) {
        if (!group) return;
        group.traverse(object => {
            if (object.geometry) object.geometry.dispose();
            if (object.material) {
                const materials = Array.isArray(object.material) ? object.material : [object.material];
                materials.forEach(material => material.dispose());
            }
        });
        state.scene.remove(group);
    }

    function buildEnvironment() {
        if (!state.scene || !state.THREE) return;
        disposeGroup(state.environment);
        state.flags = [];
        state.petals = null;
        const THREE = state.THREE;
        const group = new THREE.Group();
        state.environment = group;
        state.scene.add(group);
        const preset = state.arena;
        const palettes = {
            temple: [0x9cc8d0, 0x71866b, 0x4c7554, .012],
            sakura: [0xc6d8df, 0x8e9b7a, 0x617b5a, .009],
            bamboo: [0x91b3a0, 0x6a7950, 0x3e603e, .02],
            castle: [0xa7c1d2, 0x6e8068, 0x526d49, .014],
            cyberpunk: [0x151b3b, 0x241d41, 0x191b32, .035]
        };
        const [sky, fogColor, ground, fogDensity] = palettes[preset];
        state.scene.background = new THREE.Color(sky);
        state.scene.fog = new THREE.FogExp2(fogColor, fogDensity);
        const floor = makeMesh(new THREE.PlaneGeometry(32, 28),
            createMaterial(THREE, ground, { roughness: 1 }), 0, -.08, -2, group);
        floor.rotation.x = -Math.PI / 2;
        floor.castShadow = false;
        floor.receiveShadow = true;
        const arena = makeMesh(new THREE.CylinderGeometry(3.2, 3.35, .15, 48),
            createMaterial(THREE, preset === 'cyberpunk' ? 0x31304c : 0x9c896b),
            0, .015, .35, group);
        arena.receiveShadow = true;
        addBox(group, 0, -.02, .35, 5.7, .07, 4.3,
            preset === 'cyberpunk' ? 0x424365 : 0xc3ac7f);
        if (preset === 'temple') buildTemple(group);
        if (preset === 'sakura') buildSakuraGarden(group);
        if (preset === 'bamboo') buildBambooForest(group);
        if (preset === 'castle') buildCastle(group);
        if (preset === 'cyberpunk') buildCyberpunk(group);
        if (preset !== 'sakura' && preset !== 'castle' && preset !== 'cyberpunk') {
            addSakuraTree(group, -5.3, -3.8, .8);
            addSakuraTree(group, 5.4, -4.1, .78);
        }
        createPetals(group);
        if (state.slash) state.scene.add(state.slash);
        if (state.sparks) state.scene.add(state.sparks.points);
        state.flags.forEach(flag => {
            flag.userData.basePositions = flag.geometry.attributes.position.array.slice();
        });
    }

    function createSparks(THREE) {
        const count = 28;
        const positions = new Float32Array(count * 3);
        const geometry = new THREE.BufferGeometry();
        const attribute = new THREE.BufferAttribute(positions, 3);
        attribute.setUsage(THREE.DynamicDrawUsage);
        geometry.setAttribute('position', attribute);
        const material = new THREE.PointsMaterial({
            color: 0xffdf8b, size: .09, transparent: true,
            opacity: 0, depthWrite: false
        });
        return {
            points: new THREE.Points(geometry, material),
            velocities: [],
            origin: new THREE.Vector3(),
            startedAt: 0
        };
    }

    function setSparks(position, color) {
        if (!state.sparks) return;
        const attribute = state.sparks.points.geometry.attributes.position;
        const velocities = [];
        state.sparks.origin.copy(position);
        state.sparks.points.material.color.setHex(color || 0xffdf8b);
        for (let index = 0; index < attribute.count; index++) {
            attribute.setXYZ(index, state.sparks.origin.x, state.sparks.origin.y, state.sparks.origin.z);
            velocities.push([
                (Math.random() - .5) * 3.2,
                Math.random() * 2.8,
                (Math.random() - .5) * 1.3
            ]);
        }
        attribute.needsUpdate = true;
        state.sparks.velocities = velocities;
        state.sparks.startedAt = performance.now();
        state.sparks.points.material.opacity = .95;
    }

    function createWeapon(THREE, model, profile, side) {
        const socket = model.getObjectByName(profile.weaponSocket);
        const sheathSocket = model.getObjectByName(profile.sheathSocket);
        if (!socket || !sheathSocket) {
            throw new Error('Weapon attachment bones are missing for ' + side + '.');
        }
        const sword = new THREE.Group();
        sword.name = side + '-katana';
        sword.position.set(profile.weaponOffset[0], profile.weaponOffset[1], profile.weaponOffset[2]);
        sword.rotation.set(profile.weaponRotation[0], profile.weaponRotation[1], profile.weaponRotation[2]);

        const wrapMaterial = new THREE.MeshStandardMaterial({
            color: side === 'player' ? 0x33231f : 0x48251e,
            roughness: .78
        });
        const metalMaterial = new THREE.MeshStandardMaterial({
            color: 0xd8e8ef,
            metalness: .94,
            roughness: .19,
            emissive: side === 'player' ? 0x123947 : 0x452017,
            emissiveIntensity: .28
        });
        const guardMaterial = new THREE.MeshStandardMaterial({
            color: side === 'player' ? 0xb47c36 : 0x87704a,
            metalness: .82,
            roughness: .3
        });
        const countMesh = mesh => {
            mesh.castShadow = true;
            mesh.receiveShadow = true;
            sword.add(mesh);
            return mesh;
        };

        const handle = countMesh(new THREE.Mesh(
            new THREE.CylinderGeometry(.032, .036, .32, 10), wrapMaterial));
        handle.rotation.x = Math.PI / 2;
        handle.position.z = -.12;

        const pommel = countMesh(new THREE.Mesh(
            new THREE.SphereGeometry(.041, 10, 8), guardMaterial));
        pommel.position.z = -.3;

        const guard = countMesh(new THREE.Mesh(
            new THREE.CylinderGeometry(.09, .09, .028, 14), guardMaterial));
        guard.rotation.x = Math.PI / 2;
        guard.position.z = .045;

        const bladeShape = new THREE.Shape();
        bladeShape.moveTo(-.037, 0);
        bladeShape.lineTo(.037, 0);
        bladeShape.lineTo(.028, .52);
        bladeShape.lineTo(.018, .78);
        bladeShape.lineTo(.008, .93);
        bladeShape.lineTo(0, 1.02);
        bladeShape.lineTo(-.008, .93);
        bladeShape.lineTo(-.018, .78);
        bladeShape.lineTo(-.028, .52);
        bladeShape.closePath();
        const bladeGeometry = new THREE.ExtrudeGeometry(bladeShape, {
            depth: .014, bevelEnabled: true, bevelSegments: 1,
            steps: 1, bevelSize: .004, bevelThickness: .004
        });
        bladeGeometry.rotateX(Math.PI / 2);
        const blade = countMesh(new THREE.Mesh(bladeGeometry, metalMaterial));
        blade.position.set(0, .007, .045);

        const edge = countMesh(new THREE.Mesh(
            new THREE.BoxGeometry(.008, .009, .76),
            new THREE.MeshStandardMaterial({
                color: 0xe9fbff, emissive: 0x6ab8ce, emissiveIntensity: .42,
                metalness: .82, roughness: .22
            })));
        edge.position.set(.024, .012, .54);

        for (let index = 0; index < 5; index++) {
            const wrap = countMesh(new THREE.Mesh(
                new THREE.CylinderGeometry(.039, .039, .014, 8), guardMaterial));
            wrap.rotation.x = Math.PI / 2;
            wrap.position.z = -.24 + index * .048;
        }

        const tip = new THREE.Object3D();
        tip.position.set(0, .012, 1.07);
        sword.add(tip);
        socket.add(sword);

        const trailPoints = new Float32Array(12 * 3);
        const trailVertices = new Float32Array(12 * 2 * 3);
        const trailGeometry = new THREE.BufferGeometry();
        trailGeometry.setAttribute('position', new THREE.BufferAttribute(trailVertices, 3));
        const trailIndices = [];
        for (let index = 0; index < 11; index++) {
            const first = index * 2;
            trailIndices.push(first, first + 1, first + 2, first + 1, first + 3, first + 2);
        }
        trailGeometry.setIndex(trailIndices);
        const trail = new THREE.Mesh(trailGeometry, new THREE.MeshBasicMaterial({
            color: side === 'player' ? 0x9cf2ff : 0xffa28d,
            transparent: true,
            opacity: .72,
            side: THREE.DoubleSide,
            depthWrite: false,
            blending: THREE.AdditiveBlending
        }));
        trail.frustumCulled = false;
        trail.visible = false;
        state.scene.add(trail);

        return {
            attached: sword.parent === socket,
            socketName: socket.name,
            sheathSocketName: sheathSocket.name,
            sword,
            tip,
            trail,
            trailPoints,
            trailVertices,
            trailCount: 0,
            tipPosition: new THREE.Vector3(),
            tangent: new THREE.Vector3(),
            viewDirection: new THREE.Vector3(),
            ribbonSide: new THREE.Vector3(),
            trailCurrent: new THREE.Vector3(),
            setDrawn(visible) {
                sword.visible = visible;
            },
            dispose() {
                socket.remove(sword);
                state.scene.remove(trail);
                sword.traverse(object => {
                    if (!object.isMesh) return;
                    object.geometry.dispose();
                    if (Array.isArray(object.material)) object.material.forEach(material => material.dispose());
                    else object.material.dispose();
                });
                trail.geometry.dispose();
                trail.material.dispose();
            },
            meshCount: 10
        };
    }

    function updateWeaponTrail(actor) {
        const weapon = actor.weapon;
        const active = actor.animation.getStrikePhase() !== null && weapon.sword.visible;
        if (!active) {
            weapon.trail.visible = false;
            weapon.trailCount = 0;
            return;
        }
        weapon.tip.getWorldPosition(weapon.tipPosition);
        for (let index = Math.min(weapon.trailCount, 11); index > 0; index--) {
            const offset = index * 3;
            const previous = offset - 3;
            weapon.trailPoints[offset] = weapon.trailPoints[previous];
            weapon.trailPoints[offset + 1] = weapon.trailPoints[previous + 1];
            weapon.trailPoints[offset + 2] = weapon.trailPoints[previous + 2];
        }
        weapon.trailPoints[0] = weapon.tipPosition.x;
        weapon.trailPoints[1] = weapon.tipPosition.y;
        weapon.trailPoints[2] = weapon.tipPosition.z;
        weapon.trailCount = Math.min(12, weapon.trailCount + 1);
        const cameraPosition = state.camera.position;
        for (let index = 0; index < weapon.trailCount; index++) {
            const offset = index * 3;
            const current = weapon.trailCurrent.set(
                weapon.trailPoints[offset], weapon.trailPoints[offset + 1],
                weapon.trailPoints[offset + 2]);
            const newerOffset = Math.max(0, index - 1) * 3;
            const olderOffset = Math.min(weapon.trailCount - 1, index + 1) * 3;
            weapon.tangent.set(
                weapon.trailPoints[newerOffset] - weapon.trailPoints[olderOffset],
                weapon.trailPoints[newerOffset + 1] - weapon.trailPoints[olderOffset + 1],
                weapon.trailPoints[newerOffset + 2] - weapon.trailPoints[olderOffset + 2]);
            weapon.viewDirection.subVectors(cameraPosition, current);
            weapon.ribbonSide.crossVectors(weapon.tangent, weapon.viewDirection);
            if (weapon.ribbonSide.lengthSq() < .000001) weapon.ribbonSide.set(0, 0, 1);
            weapon.ribbonSide.normalize().multiplyScalar(.055 * (1 - index / 13));
            const vertex = index * 6;
            weapon.trailVertices[vertex] = current.x + weapon.ribbonSide.x;
            weapon.trailVertices[vertex + 1] = current.y + weapon.ribbonSide.y;
            weapon.trailVertices[vertex + 2] = current.z + weapon.ribbonSide.z;
            weapon.trailVertices[vertex + 3] = current.x - weapon.ribbonSide.x;
            weapon.trailVertices[vertex + 4] = current.y - weapon.ribbonSide.y;
            weapon.trailVertices[vertex + 5] = current.z - weapon.ribbonSide.z;
        }
        weapon.trail.geometry.attributes.position.needsUpdate = true;
        weapon.trail.geometry.setDrawRange(0, Math.max(0, (weapon.trailCount - 1) * 6));
        weapon.trail.visible = weapon.trailCount > 1;
    }

    function createActor(side, modelId) {
        const THREE = state.THREE;
        const asset = state.models[modelId];
        const model = asset.scene;
        model.traverse(object => {
            if (object.isBone && object.userData.jepsRestQuaternion) {
                object.quaternion.copy(object.userData.jepsRestQuaternion);
                object.position.copy(object.userData.jepsRestPosition);
            }
        });
        model.scale.setScalar(1);
        model.position.set(0, 0, 0);
        const bounds = new THREE.Box3().setFromObject(model);
        const height = Math.max(.1, bounds.max.y - bounds.min.y);
        const scale = 1.72 / height;
        model.scale.setScalar(scale);
        model.position.y = -bounds.min.y * scale;
        const root = new THREE.Group();
        root.name = side + '-fighter';
        root.position.set(side === 'player' ? -1.62 : 1.62, 0, .55);
        root.rotation.y = side === 'player' ? Math.PI / 2 : -Math.PI / 2;
        root.add(model);
        state.scene.add(root);
        const weapon = createWeapon(THREE, model, asset.profile, side);
        const animation = new CharacterAnimationController(
            THREE, model, asset.animations, asset.profile, weapon);
        animation.play('Idle');
        return {
            side,
            modelId,
            model,
            root,
            baseX: root.position.x,
            baseZ: root.position.z,
            skinnedMeshes: asset.skinnedMeshes,
            profile: asset.profile,
            weapon,
            motion: null,
            introStartedAt: 0,
            reactionGeneration: 0,
            animation
        };
    }

    function rebuildActors() {
        Object.values(state.actors).forEach(actor => {
            actor.animation.dispose();
            actor.weapon.dispose();
            state.scene.remove(actor.root);
        });
        state.actors = {
            player: createActor('player', state.playerCharacter),
            opponent: createActor('opponent', state.opponentCharacter)
        };
    }

    function beginIntro() {
        if (!state.ready) return;
        const now = performance.now();
        state.introStartedAt = now;
        Object.values(state.actors).forEach(actor => {
            actor.root.position.x = actor.side === 'player' ? -3.8 : 3.8;
            actor.introStartedAt = now;
            actor.weapon.setDrawn(false);
            actor.animation.play('Run');
        });
        scheduleRender();
    }

    function actorByName(name) {
        return state.actors[name === 'opponent' ? 'opponent' : 'player'];
    }

    function normalizeCombatSide(value) {
        const side = String(value || '').toUpperCase();
        if (['PLAYER', 'HUMAN'].includes(side)) return 'PLAYER';
        if (['OPPONENT', 'AI', 'BOT', 'RONIN'].includes(side)) return 'OPPONENT';
        return side === 'BOTH' ? 'BOTH' : 'OPPONENT';
    }

    function resolveActionName(value) {
        const key = normalizeName(value);
        return actionAliases[key] || value;
    }

    function setActorMotion(actor, profile, startedAt) {
        actor.motion = {
            startedAt,
            duration: profile.duration,
            forward: profile.forward || 0,
            lateral: profile.lateral || 0
        };
    }

    function cancelIntro(actor) {
        if (!actor.introStartedAt) return;
        actor.introStartedAt = 0;
        actor.root.position.set(actor.baseX, 0, actor.baseZ);
    }

    function beginStrike(side, move) {
        const actor = actorByName(side === 'OPPONENT' ? 'opponent' : 'player');
        const target = actorByName(side === 'OPPONENT' ? 'player' : 'opponent');
        const moveName = resolveActionName(move);
        const key = normalizeName(moveName);
        const profile = strikeProfiles[key];
        if (!profile || !actor.animation.play(moveName)) return;
        cancelIntro(actor);
        actor.motion = null;
        const targetGeneration = ++target.reactionGeneration;
        const startedAt = performance.now();
        const combatSpeed = .78;
        const event = {
            type: 'strike',
            side,
            move: moveName,
            startedAt,
            duration: profile.duration * combatSpeed,
            impactAt: profile.impact * combatSpeed,
            clashAt: profile.clash ? profile.clash * combatSpeed : undefined,
            impactTriggered: false,
            clashTriggered: false,
            targetState: profile.hit,
            targetGeneration
        };
        state.combatEvents.push(event);
        setActorMotion(actor, { duration: profile.duration * combatSpeed, forward: profile.forward }, startedAt);
        if (key === 'counterattack') target.animation.play('SwordBlock');
        scheduleRender();
    }

    function beginClash(side) {
        const attacker = actorByName(side === 'OPPONENT' ? 'opponent' : 'player');
        const target = actorByName(side === 'OPPONENT' ? 'player' : 'opponent');
        cancelIntro(attacker);
        cancelIntro(target);
        attacker.reactionGeneration++;
        target.reactionGeneration++;
        const startedAt = performance.now();
        [attacker, target].forEach(actor => setActorMotion(actor, {
            duration: .78,
            forward: .82,
            lateral: actor.side === 'player' ? .32 : -.32
        }, startedAt));
        attacker.animation.play('Parry');
        target.animation.play('Parry');
        state.combatEvents.push({
            type: 'clash',
            side,
            startedAt,
            duration: .78,
            clashAt: .32,
            clashTriggered: false
        });
        scheduleRender();
    }

    function triggerImpact(event, now) {
        const target = actorByName(event.side === 'OPPONENT' ? 'player' : 'opponent');
        const attacker = actorByName(event.side === 'OPPONENT' ? 'opponent' : 'player');
        if (event.targetGeneration !== target.reactionGeneration) return;
        cancelIntro(target);
        target.motion = null;
        target.root.position.set(target.baseX, 0, target.baseZ);
        if (event.targetState) target.animation.play(event.targetState);
        const position = new state.THREE.Vector3(
            target.root.position.x, 1.18, target.root.position.z);
        const color = event.side === 'OPPONENT' ? 0xffa28d : 0x9cf2ff;
        setSparks(position, event.targetState === 'Knockback' ? 0xffd173 : color);
        state.slash.position.copy(position);
        state.slash.scale.setScalar(event.move === 'HeavySlash' ? .92 : .66);
        state.slash.material.color.setHex(color);
        state.slash.material.opacity = .94;
        state.slash.visible = true;
        state.impactEffect = { startedAt: now, duration: .32 };
        if (event.move === 'HeavySlash' || event.move === 'SpecialAttack'
                || event.move === 'CounterAttack') {
            state.cameraShake = { startedAt: now, duration: .18, strength: .025 };
        }
        attacker.weapon.trail.material.opacity = .9;
    }

    function triggerWeaponClash(event, now) {
        const attacker = actorByName(event.side === 'OPPONENT' ? 'opponent' : 'player');
        const defender = actorByName(event.side === 'OPPONENT' ? 'player' : 'opponent');
        const first = attacker.weapon.tip.getWorldPosition(attacker.weapon.tipPosition);
        const second = defender.weapon.tip.getWorldPosition(defender.weapon.tipPosition);
        const position = first.clone().lerp(second, .5);
        setSparks(position, 0xffe6a1);
        state.slash.position.copy(position);
        state.slash.scale.setScalar(.42);
        state.slash.material.color.setHex(0xffefb0);
        state.slash.material.opacity = 1;
        state.slash.visible = true;
        state.impactEffect = { startedAt: now, duration: .24 };
        state.cameraShake = { startedAt: now, duration: .16, strength: .016 };
    }

    function startSequence(sequence, side) {
        const action = resolveActionName(sequence);
        const key = normalizeName(action);
        const sides = side === 'BOTH' ? ['PLAYER', 'OPPONENT'] : [side];
        if (strikeProfiles[key]) {
            sides.forEach(attacker => beginStrike(attacker, action));
            return;
        }
        if (key === 'parry') {
            beginClash(side === 'BOTH' ? 'PLAYER' : side);
            return;
        }
        const movement = {
            dodgeleft: { duration: .68, lateral: -.3 },
            dodgeright: { duration: .68, lateral: .3 },
            backstep: { duration: .62, forward: -.28 }
        }[key];
        sides.forEach(attacker => {
            const actor = actorByName(attacker === 'OPPONENT' ? 'opponent' : 'player');
            cancelIntro(actor);
            if (actor.animation.play(action)) {
                actor.reactionGeneration++;
                if (movement) setActorMotion(actor, movement, performance.now());
            }
        });
        scheduleRender();
    }

    function handleEvent(event) {
        if (event.type === 'attack') {
            const move = event.move || attackMoves[state.attackSequenceIndex++ % attackMoves.length];
            if (event.side === 'BOTH') {
                beginStrike('PLAYER', move);
                beginStrike('OPPONENT', move);
            } else {
                beginStrike(event.side, move);
            }
        } else if (event.type === 'sequence') {
            startSequence(event.sequence, normalizeCombatSide(event.side));
        } else if (event.type === 'animation') {
            const actor = actorByName(event.actor);
            if (actor) {
                cancelIntro(actor);
                if (actor.animation.play(resolveActionName(event.animation))) {
                    actor.reactionGeneration++;
                }
            }
            scheduleRender();
        } else if (event.type === 'result') {
            Object.values(state.actors).forEach(cancelIntro);
            Object.values(state.actors).forEach(actor => actor.reactionGeneration++);
            if (event.outcome === 'WIN') {
                state.actors.player.animation.play('VictoryPose');
                state.actors.opponent.animation.play('DefeatPose');
            } else if (event.outcome === 'LOSE') {
                state.actors.player.animation.play('DefeatPose');
                state.actors.opponent.animation.play('VictoryPose');
            } else {
                state.actors.player.animation.play('SwordBlock');
                state.actors.opponent.animation.play('SwordBlock');
            }
            state.combatEvents.length = 0;
            scheduleRender();
        }
    }

    function updateEffects(time, now, delta) {
        if (state.petals) {
            const attribute = state.petals.points.geometry.attributes.position;
            state.petals.velocities.forEach((velocity, index) => {
                let x = attribute.getX(index) + velocity[0] * delta + Math.sin(time + velocity[3]) * .002;
                let y = attribute.getY(index) - velocity[1] * delta;
                let z = attribute.getZ(index) + velocity[2] * delta;
                if (y < -.1) {
                    x = (Math.random() - .5) * 14;
                    y = 4.5 + Math.random() * 2.5;
                    z = (Math.random() - .5) * 12 - 2;
                }
                attribute.setXYZ(index, x, y, z);
            });
            attribute.needsUpdate = true;
        }
        state.flags.forEach(flag => {
            const attribute = flag.geometry.attributes.position;
            const base = flag.userData.basePositions;
            for (let index = 0; index < attribute.count; index++) {
                const x = base[index * 3];
                const y = base[index * 3 + 1];
                const wave = reducedMotion ? 0 : Math.sin(time * 2.2 + x * 3 + y * 4) * .07;
                attribute.setZ(index, base[index * 3 + 2] + wave);
            }
            attribute.needsUpdate = true;
        });
        if (state.sparks && state.sparks.startedAt) {
            const elapsed = (now - state.sparks.startedAt) / 1000;
            const attribute = state.sparks.points.geometry.attributes.position;
            state.sparks.velocities.forEach((velocity, index) => {
                attribute.setXYZ(index,
                    state.sparks.origin.x + velocity[0] * elapsed,
                    state.sparks.origin.y + velocity[1] * elapsed - 2.3 * elapsed * elapsed,
                    state.sparks.origin.z + velocity[2] * elapsed);
            });
            attribute.needsUpdate = true;
            state.sparks.points.material.opacity = Math.max(0, 1 - elapsed * 2.4);
        }
        if (state.impactEffect) {
            const elapsed = (now - state.impactEffect.startedAt) / (state.impactEffect.duration * 1000);
            state.slash.scale.multiplyScalar(1 + delta * 1.7);
            state.slash.material.opacity = Math.max(0, .94 * (1 - elapsed));
            if (elapsed >= 1) {
                state.slash.visible = false;
                state.impactEffect = null;
            }
        }
        if (state.cameraShake) {
            const elapsed = (now - state.cameraShake.startedAt) / (state.cameraShake.duration * 1000);
            if (elapsed >= 1) {
                state.camera.position.copy(state.cameraBasePosition);
                state.cameraShake = null;
            } else {
                const falloff = 1 - elapsed;
                const amount = state.cameraShake.strength * falloff;
                state.camera.position.copy(state.cameraBasePosition);
                state.camera.position.x += Math.sin(now * .075) * amount;
                state.camera.position.y += Math.cos(now * .092) * amount * .45;
            }
        }
    }

    function updateActors(now, delta) {
        Object.values(state.actors).forEach(actor => {
            if (actor.introStartedAt) {
                const progress = Math.min(1, (now - actor.introStartedAt) / 880);
                const eased = 1 - Math.pow(1 - progress, 3);
                actor.root.position.x = actor.side === 'player'
                    ? -3.8 + (3.8 - 1.62) * eased
                    : 3.8 - (3.8 - 1.62) * eased;
                if (progress >= 1) {
                    actor.introStartedAt = 0;
                    actor.root.position.x = actor.baseX;
                    actor.animation.play('DrawWeapon');
                }
            } else if (actor.motion) {
                const progress = Math.min(1, (now - actor.motion.startedAt) / (actor.motion.duration * 1000));
                const amount = Math.sin(progress * Math.PI);
                const facing = actor.side === 'player' ? 1 : -1;
                actor.root.position.x = actor.baseX + facing * actor.motion.forward * amount;
                actor.root.position.z = actor.baseZ + actor.motion.lateral * amount;
                if (progress >= 1) actor.motion = null;
            } else {
                actor.root.position.x = actor.baseX;
                actor.root.position.z = actor.baseZ;
            }
            actor.animation.update(delta);
            updateWeaponTrail(actor);
        });
        updateCombatEvents(now);
    }

    function updateCombatEvents(now) {
        for (let index = state.combatEvents.length - 1; index >= 0; index--) {
            const event = state.combatEvents[index];
            const elapsed = (now - event.startedAt) / 1000;
            if (event.clashAt !== undefined && !event.clashTriggered && elapsed >= event.clashAt) {
                event.clashTriggered = true;
                triggerWeaponClash(event, now);
            }
            if (event.type === 'strike' && !event.impactTriggered && elapsed >= event.impactAt) {
                event.impactTriggered = true;
                triggerImpact(event, now);
            }
            if (elapsed >= event.duration) state.combatEvents.splice(index, 1);
        }
    }

    function render() {
        state.animationFrame = 0;
        if (!state.ready || state.disposed || document.hidden || !state.visible) return;
        const now = performance.now();
        const delta = Math.min(state.clock.getDelta(), .05);
        const time = now / 1000;
        updateActors(now, delta);
        updateEffects(time, now, delta);
        state.renderer.render(state.scene, state.camera);
        scheduleRender();
    }

    function scheduleRender() {
        if (!state.animationFrame && state.ready && !state.disposed
                && !document.hidden && state.visible) {
            state.animationFrame = requestAnimationFrame(render);
        }
    }

    window.addEventListener('pagehide', api.dispose, { once: true });
})();
