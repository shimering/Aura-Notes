import createDOMPurify from 'dompurify';
import { pictureWraps } from './pageObjects';
import { noteLinkHref } from './noteLinks';
import { MEDIA_ID_PATTERN, MEDIA_URL_PATTERN, mediaUrlFor } from '../services/mediaService';

const tags = [
  'p', 'div', 'br', 'hr', 'span', 'font', 'b', 'strong', 'i', 'em', 'u', 's',
  'strike', 'del', 'mark', 'blockquote', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6',
  'ul', 'ol', 'li', 'pre', 'code', 'sub', 'sup', 'a', 'img',
  'table', 'colgroup', 'col', 'thead', 'tbody', 'tfoot', 'tr', 'th', 'td',
];
export const cellFormula = /^=(?:[A-Z]{1,3}[1-9]\d{0,2}|#REF!)(?: *[+-] *(?:[A-Z]{1,3}[1-9]\d{0,2}|#REF!))+$/i;
const imageData = /^data:image\/(?:png|jpeg|gif|webp|avif|bmp);base64,[a-z0-9+/]+={0,2}$/i;
export const pdfData = /^data:application\/pdf;base64,[a-z0-9+/]+={0,2}$/i;
const colorValue = /^(?:#[0-9a-f]{3,8}|[a-z]+|(?:rgba?|hsla?)\([0-9.,%\s+/-]+\))$/i;
const decorationValue = /^(?:none|underline|line-through)(?: (?:underline|line-through))*$/;
const formattingStyles = {
  color: colorValue,
  'background-color': colorValue,
  'font-weight': /^(?:normal|bold|[1-9]00)$/,
  'font-style': /^(?:normal|italic|oblique)$/,
  'font-family': /^(?:[a-z\s"'-]+,\s*)*[a-z\s"'-]+$/i,
  'font-size': /^(?:\d{1,3}(?:\.\d+)?(?:px|pt|em|rem|%)|xx-small|x-small|small|medium|large|x-large|xx-large|xxx-large)$/,
  'text-align': /^(?:left|right|center|justify|start|end)$/,
  'margin-left': /^(?:0|[1-9]\d{0,2}px)$/,
  'margin-right': /^(?:0|[1-9]\d{0,2}px)$/,
  'text-decoration': decorationValue,
  'text-decoration-line': decorationValue,
};
const cellStyles = {
  ...formattingStyles,
  'vertical-align': /^(top|middle|bottom|baseline)$/,
  direction: /^(rtl|ltr)$/,
  ...Object.fromEntries(['top', 'right', 'bottom', 'left'].flatMap(side => [
    [`border-${side}-color`, colorValue],
    [`border-${side}-style`, /^(none|solid|dashed|dotted|double|hidden)$/],
    [`border-${side}-width`, /^(thin|medium|thick|\d{1,2}(?:\.\d+)?(?:px|pt))$/],
    [`padding-${side}`, /^\d{1,2}(?:\.\d+)?(?:px|pt)$/],
  ])),
};
const positionStyles = {
  left: /^-?\d{1,5}px$/,
  top: /^-?\d{1,5}px$/,
};
const pictureStyles = {
  ...positionStyles,
  width: /^[1-9]\d{0,3}px$/,
  rotate: /^-?\d{1,3}(?:\.\d{1,3})?deg$/,
};
let purifier: ReturnType<typeof createDOMPurify> | undefined;

export function sanitizeNoteHtml(html: string): string {
  // Node-only storage tests have no renderer. Every browser sink also sanitizes.
  if (typeof window === 'undefined') return html;
  if (!purifier) {
    purifier = createDOMPurify(window);
    purifier.addHook('uponSanitizeAttribute', (node, attribute) => {
      if (attribute.attrName === 'src') {
        if (node.nodeName !== 'IMG') {
          attribute.keepAttr = false;
        } else if (imageData.test(attribute.attrValue) || MEDIA_URL_PATTERN.test(attribute.attrValue)) {
          attribute.keepAttr = true;
        } else if (attribute.attrValue.startsWith('blob:')) {
          const mediaId = node.getAttribute('data-media-id') ?? '';
          if (MEDIA_ID_PATTERN.test(mediaId)) {
            attribute.attrValue = mediaUrlFor(mediaId);
            attribute.keepAttr = true;
          } else {
            attribute.keepAttr = false;
          }
        } else {
          attribute.keepAttr = false;
        }
      } else if (attribute.attrName === 'href') {
        if (node.nodeName !== 'A') {
          attribute.keepAttr = false;
        } else if (
          pdfData.test(attribute.attrValue)
          || noteLinkHref.test(attribute.attrValue)
          || MEDIA_URL_PATTERN.test(attribute.attrValue)
        ) {
          attribute.keepAttr = true;
        } else if (attribute.attrValue.startsWith('blob:')) {
          const mediaId = node.getAttribute('data-media-id') ?? '';
          if (MEDIA_ID_PATTERN.test(mediaId)) {
            attribute.attrValue = mediaUrlFor(mediaId);
            attribute.keepAttr = true;
          } else {
            attribute.keepAttr = false;
          }
        } else {
          attribute.keepAttr = false;
        }
      } else if (attribute.attrName === 'data-media-id') {
        attribute.keepAttr = ['IMG', 'A'].includes(node.nodeName) && MEDIA_ID_PATTERN.test(attribute.attrValue);
      } else if (attribute.attrName === 'align') {
        attribute.keepAttr = /^(left|right|center|justify)$/.test(attribute.attrValue);
      } else if (attribute.attrName === 'size') {
        attribute.keepAttr = node.nodeName === 'FONT' && /^[1-7]$/.test(attribute.attrValue);
      } else if (attribute.attrName === 'face') {
        attribute.keepAttr = node.nodeName === 'FONT' && formattingStyles['font-family'].test(attribute.attrValue);
      } else if (attribute.attrName === 'color') {
        attribute.keepAttr = colorValue.test(attribute.attrValue.trim());
      } else if (attribute.attrName === 'data-picture-layer') {
        attribute.keepAttr = node.nodeName === 'IMG' && ['front', 'back'].includes(attribute.attrValue);
      } else if (attribute.attrName === 'data-picture-wrap') {
        attribute.keepAttr = node.nodeName === 'IMG' && Object.hasOwn(pictureWraps, attribute.attrValue);
      } else if (attribute.attrName === 'data-note-positioned') {
        attribute.keepAttr = ['P', 'DIV'].includes(node.nodeName) && attribute.attrValue === 'true';
      } else if (attribute.attrName === 'data-note-table') {
        attribute.keepAttr = node.nodeName === 'DIV' && attribute.attrValue === 'true';
      } else if (attribute.attrName === 'data-note-id') {
        // Stable ids let arrows stay attached to the objects they connect.
        const href = node.getAttribute('href') ?? '';
        const isAttachmentLink = node.nodeName === 'A' && node.hasAttribute('download') && (
          pdfData.test(href)
          || MEDIA_URL_PATTERN.test(href)
          || (href.startsWith('blob:') && MEDIA_ID_PATTERN.test(node.getAttribute('data-media-id') ?? ''))
        );
        attribute.keepAttr = (node.nodeName === 'IMG'
          || (['P', 'DIV'].includes(node.nodeName) && node.getAttribute('data-note-positioned') === 'true')
          || isAttachmentLink)
          && /^[A-Za-z0-9_-]{6,64}$/.test(attribute.attrValue);
      } else if (['colspan', 'rowspan'].includes(attribute.attrName)) {
        attribute.keepAttr = ['TD', 'TH'].includes(node.nodeName) && /^[1-9]\d{0,2}$/.test(attribute.attrValue);
      } else if (attribute.attrName === 'data-merge-slot') {
        attribute.keepAttr = node.nodeName === 'DIV' && /^\d{1,3},\d{1,3}$/.test(attribute.attrValue)
          && ['TD', 'TH'].includes(node.parentElement?.nodeName ?? '');
      } else if (attribute.attrName === 'data-cell-formula') {
        attribute.keepAttr = ['TD', 'TH'].includes(node.nodeName) && cellFormula.test(attribute.attrValue);
      } else if (attribute.attrName === 'style') {
        const css = node.ownerDocument.createElement('span').style;
        css.cssText = attribute.attrValue;
        const styles = node.nodeName === 'IMG' ? { ...formattingStyles, ...pictureStyles }
          : node.getAttribute('data-note-positioned') === 'true' && ['P', 'DIV'].includes(node.nodeName)
            ? { ...formattingStyles, ...pictureStyles, 'min-height': pictureStyles.width, scale: /^(?:[1-9]\d{0,5}(?:\.\d{1,6})?|0\.\d{0,5}[1-9]\d{0,5})$/ }
            : ['COL', 'TABLE'].includes(node.nodeName) ? { width: /^[1-9]\d{0,5}px$/ }
            : ['TD', 'TH'].includes(node.nodeName) ? cellStyles
            : node.nodeName === 'TR' ? { height: pictureStyles.width } : formattingStyles;
        attribute.attrValue = Object.entries(styles).flatMap(([property, allowed]) => {
          const value = css.getPropertyValue(property);
          return allowed.test(value) ? [`${property}: ${value};`] : [];
        }).join(' ');
        attribute.keepAttr = attribute.attrValue.length > 0;
      }
    });
    purifier.addHook('afterSanitizeAttributes', (node) => {
      if (node.nodeName === 'IMG' && !node.hasAttribute('src')) node.remove();
      if (node.nodeName === 'A' && !node.hasAttribute('href')) node.removeAttribute('download');
    });
  }
  return purifier.isSupported
    ? purifier.sanitize(html, {
      ALLOWED_TAGS: tags,
      ALLOWED_ATTR: ['style', 'color', 'start', 'reversed', 'value', 'align', 'size', 'face',
        'src', 'alt', 'href', 'download', 'data-media-id', 'data-picture-wrap', 'data-picture-layer', 'data-note-positioned', 'data-note-table',
        'data-note-id', 'data-cell-formula', 'data-merge-slot', 'colspan', 'rowspan'],
      ADD_DATA_URI_TAGS: ['a'],
      ALLOW_DATA_ATTR: false,
      ALLOW_ARIA_ATTR: false,
    })
    : plainTextToNoteHtml(html);
}

export function plainTextToNoteHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\r\n?|\n/g, '<br>');
}
