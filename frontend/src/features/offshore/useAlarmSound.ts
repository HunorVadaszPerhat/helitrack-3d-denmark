import { useEffect, useState } from 'react';

const REPEAT_MS = 3000;

/**
 * Two tones every three seconds while `on` (Sub-Task 3.5.3).
 *
 * @returns true if the browser does not let the page sound. It waits for a click or a key first.
 */
export function useAlarmSound(on: boolean): boolean {
  const [blocked, setBlocked] = useState(false);
  useEffect(() => {
    if (!on) return;
    if (typeof AudioContext === 'undefined') {
      setBlocked(true);
      return () => setBlocked(false);
    }
    const audio = new AudioContext();
    const sound = () => {
      const running = audio.state === 'running';
      setBlocked(!running);
      if (!running) return;
      [880, 660].forEach((frequency, index) => {
        const start = audio.currentTime + index * 0.3;
        const volume = audio.createGain();
        volume.gain.value = 0.2;
        volume.connect(audio.destination);
        const tone = audio.createOscillator();
        tone.frequency.value = frequency;
        tone.connect(volume);
        tone.start(start);
        tone.stop(start + 0.25);
      });
    };
    const unblock = () => {
      if (audio.state !== 'running') void audio.resume().then(sound);
    };
    sound();
    const timer = window.setInterval(sound, REPEAT_MS);
    window.addEventListener('pointerdown', unblock);
    window.addEventListener('keydown', unblock);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener('pointerdown', unblock);
      window.removeEventListener('keydown', unblock);
      void audio.close();
      setBlocked(false);
    };
  }, [on]);
  return blocked;
}
