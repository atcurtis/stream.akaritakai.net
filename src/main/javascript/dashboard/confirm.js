import {useModal} from 'bootstrap-vue-next';

/**
 * Stand-in for bootstrap-vue's $bvModal.msgBoxConfirm (#290). Call from setup(); the returned function
 * shows a small OK/Cancel modal and resolves true only when the user presses OK.
 */
export function useConfirm() {
  const {create} = useModal();
  return async function confirm(body, {okTitle = 'OK', okVariant = 'primary', cancelTitle = 'Cancel'} = {}) {
    const modal = create({body, okTitle, okVariant, cancelTitle, size: 'sm', buttonSize: 'sm', noHeader: true});
    try {
      const event = await modal.show();
      return event.trigger === 'ok';
    } finally {
      modal.destroy();
    }
  };
}
