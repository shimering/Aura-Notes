import { useEffect, useState } from 'react';

function getCaretRect(focused: HTMLElement): DOMRect | null {
  const selection = window.getSelection();
  if (!selection?.rangeCount || !focused.contains(selection.anchorNode)) return null;
  const range = selection.getRangeAt(0);
  const direct = range.getBoundingClientRect();
  if (direct.height > 0) return direct;
  const firstClient = range.getClientRects()[0];
  if (firstClient && firstClient.height > 0) return firstClient;
  const { startContainer, startOffset } = range;
  const candidates: (Node | null | undefined)[] = startContainer instanceof Element
    ? [startContainer.childNodes[startOffset], startContainer.childNodes[startOffset - 1], startContainer]
    : [startContainer.parentElement];
  for (const node of candidates) {
    if (node instanceof Element && focused.contains(node)) {
      const rect = node.getBoundingClientRect();
      if (rect.height > 0) return rect;
    }
  }
  return null;
}

export function useKeyboardViewport() {
  const [keyboardOpen, setKeyboardOpen] = useState(false);

  useEffect(() => {
    const root = document.getElementById('root');
    const viewport = window.visualViewport;
    if (!root || !viewport) return;
    const touchWebKit = navigator.maxTouchPoints > 0 && window.CSS?.supports('-webkit-touch-callout', 'none');
    const standaloneWebKit = touchWebKit && window.matchMedia('(display-mode: standalone)').matches;
    let width = window.innerWidth;
    let fullHeight = Math.max(window.innerHeight, viewport.height);
    let open = false;
    let viewportFrame = 0;
    let layoutFrame = 0;
    let observedDesk: HTMLElement | null = null;
    const deskObserver = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(() => {
      if (open) revealFocused();
    });

    const syncDeskObserver = (desk: HTMLElement | null) => {
      if (!deskObserver || observedDesk === desk) return;
      if (observedDesk) deskObserver.unobserve(observedDesk);
      observedDesk = desk;
      if (desk) deskObserver.observe(desk);
    };

    const update = () => {
      const focused = document.activeElement;
      const acceptsText = (focused instanceof HTMLElement && focused.isContentEditable) || !!focused?.matches(
        '[contenteditable="true"], textarea, input:not([type]), input:is([type="text"], [type="email"], [type="search"], [type="password"], [type="number"], [type="tel"], [type="url"])',
      );
      if (width !== window.innerWidth) {
        width = window.innerWidth;
        fullHeight = Math.max(window.innerHeight, viewport.height);
      }
      if (!acceptsText && !open) fullHeight = Math.max(window.innerHeight, viewport.height);
      else fullHeight = Math.max(fullHeight, window.innerHeight, viewport.height);
      const unzoomed = Math.abs(viewport.scale - 1) < 0.05;
      const next = unzoomed && (open || acceptsText) && fullHeight - viewport.height > 100;
      if (standaloneWebKit) {
        let reservedBottom = 0;
        if (!next && unzoomed && width < 640 && screen.height > screen.width &&
          Math.abs(viewport.offsetTop) < 1 && Math.abs(window.innerHeight - viewport.height) < 2) {
          const missingHeight = screen.height - viewport.height;
          // Some portrait Home Screen apps lose exactly the status bar height
          // below the viewport but still report the full bottom safe area.
          // https://bugs.webkit.org/show_bug.cgi?id=313800
          if (missingHeight >= 44 && Math.abs(missingHeight - parseFloat(getComputedStyle(root).paddingTop)) < 2) {
            reservedBottom = missingHeight;
          }
        }
        if (reservedBottom) root.style.setProperty('--phone-toolbar-reserved-bottom', `${reservedBottom}px`);
        else root.style.removeProperty('--phone-toolbar-reserved-bottom');
      }
      // A standalone WebKit view can report different CSS and visual viewport
      // heights even with the keyboard closed. Use the measured drawable height.
      if (next || (standaloneWebKit && unzoomed)) {
        root.style.setProperty('--app-height', `${viewport.height}px`);
      } else if (open) {
        root.style.removeProperty('--app-height');
      }
      if (next) {
        root.style.setProperty('--app-top', `${viewport.offsetTop}px`);
        root.style.setProperty('--app-bottom', `${Math.max(0, window.innerHeight - viewport.height - viewport.offsetTop)}px`);
        root.dataset.keyboardOpen = 'true';
      } else if (open) {
        delete root.dataset.keyboardOpen;
        root.style.removeProperty('--app-top');
        root.style.removeProperty('--app-bottom');
        syncDeskObserver(null);
        if (touchWebKit) {
          cancelAnimationFrame(layoutFrame);
          layoutFrame = requestAnimationFrame(() => {
            // iPadOS can leave the document shifted after the keyboard closes.
            if (!open && document.scrollingElement) document.scrollingElement.scrollTop = 0;
          });
        }
      }
      if (open !== next) {
        open = next;
        setKeyboardOpen(next);
      }
      if (next) revealFocused();
    };

    const revealFocused = () => {
      const focused = document.activeElement;
      if (!open || !(focused instanceof HTMLElement) || !focused.isContentEditable) {
        syncDeskObserver(null);
        return;
      }
      const desk = focused.closest<HTMLElement>('.note-desk');
      syncDeskObserver(desk);
      if (!desk) return;
      cancelAnimationFrame(layoutFrame);
      layoutFrame = requestAnimationFrame(() => {
        if (!open || document.activeElement !== focused) return;
        const bounds = desk.getBoundingClientRect();
        if (!bounds.height) return;
        const box = focused.getBoundingClientRect();
        const caret = getCaretRect(focused);
        const topMargin = Math.min(16, Math.floor(bounds.height * 0.1));
        const bottomMargin = Math.min(36, Math.floor(bounds.height * 0.2));
        const available = bounds.height - topMargin - bottomMargin;
        const target = box.height > 0 && (box.height <= available || !caret) ? box : caret;
        if (!target || !target.height) return;
        if (target.bottom > bounds.bottom - bottomMargin) {
          desk.scrollTop += target.bottom - (bounds.bottom - bottomMargin);
        } else if (target.top < bounds.top + topMargin) {
          desk.scrollTop -= (bounds.top + topMargin) - target.top;
        }
      });
    };

    // WebKit can dispatch the resize event before the new dimensions are readable.
    const onViewportChange = touchWebKit ? () => {
      cancelAnimationFrame(viewportFrame);
      viewportFrame = requestAnimationFrame(update);
    } : update;
    window.addEventListener('resize', onViewportChange);
    viewport.addEventListener('resize', onViewportChange);
    viewport.addEventListener('scroll', onViewportChange);
    document.addEventListener('focusin', onViewportChange);
    document.addEventListener('input', revealFocused);
    document.addEventListener('selectionchange', revealFocused);
    update();
    return () => {
      cancelAnimationFrame(viewportFrame);
      cancelAnimationFrame(layoutFrame);
      deskObserver?.disconnect();
      observedDesk = null;
      window.removeEventListener('resize', onViewportChange);
      viewport.removeEventListener('resize', onViewportChange);
      viewport.removeEventListener('scroll', onViewportChange);
      document.removeEventListener('focusin', onViewportChange);
      document.removeEventListener('input', revealFocused);
      document.removeEventListener('selectionchange', revealFocused);
      delete root.dataset.keyboardOpen;
      root.style.removeProperty('--app-height');
      root.style.removeProperty('--app-top');
      root.style.removeProperty('--app-bottom');
      root.style.removeProperty('--phone-toolbar-reserved-bottom');
    };
  }, []);

  return keyboardOpen;
}
