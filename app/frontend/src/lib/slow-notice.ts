export function createSlowNotice(show: () => void, hide: () => void, delayMs = 5000) {
  let slow = 0;
  return function track() {
    let counted = false;
    const timer = setTimeout(() => {
      counted = true;
      if (slow++ === 0) show();
    }, delayMs);
    return function done() {
      clearTimeout(timer);
      if (counted && --slow === 0) hide();
      counted = false;
    };
  };
}
